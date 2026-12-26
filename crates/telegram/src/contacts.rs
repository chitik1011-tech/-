use std::collections::{BTreeMap, HashSet};

use grammers_client::{
    Client,
    peer::{Peer, User},
    tl,
};
use tg_mobile_core::{
    Contact, ContactBook, CoreError, MAX_CONTACT_PAGE_LIMIT, PeerReference,
    normalize_contact_search_query, parse_peer_reference, validate_contact_search,
};

use crate::{
    chats::{PeerRegistry, find_peer, remember_peer},
    error::api_error,
    ids::peer_id_to_core,
};

/// Save a resolved public username as an account contact through Telegram's real RPC.
pub(crate) async fn add_contact_by_username(
    client: &Client,
    peers: &PeerRegistry,
    input: &str,
) -> tg_mobile_core::Result<Contact> {
    let input = input.trim();
    let normalized = if input.starts_with('@')
        || input.starts_with("http://")
        || input.starts_with("https://")
    {
        input.to_owned()
    } else {
        format!("@{input}")
    };
    let PeerReference::Username { username } = parse_peer_reference(&normalized)? else {
        return Err(CoreError::InvalidInput(
            "adding a contact requires a public Telegram username".into(),
        ));
    };
    let Some(resolved) = client
        .resolve_username(&username)
        .await
        .map_err(|error| api_error("resolve contact username", error))?
    else {
        return Err(CoreError::InvalidInput(
            "Telegram username was not found".into(),
        ));
    };
    let grammers_client::peer::Peer::User(user) = resolved else {
        return Err(CoreError::InvalidInput(
            "username does not identify a Telegram user".into(),
        ));
    };
    if user.deleted() {
        return Err(CoreError::InvalidInput(
            "deleted Telegram users cannot be added as contacts".into(),
        ));
    }

    let tl::enums::User::User(raw_user) = &user.raw else {
        return Err(CoreError::InvalidInput(
            "Telegram user details are unavailable".into(),
        ));
    };
    let Some(access_hash) = raw_user.access_hash else {
        return Err(CoreError::InvalidInput(
            "Telegram did not provide an access hash for the contact".into(),
        ));
    };
    let input_user = tl::enums::InputUser::User(tl::types::InputUser {
        user_id: raw_user.id,
        access_hash,
    });
    let first_name = user
        .first_name()
        .filter(|name| !name.trim().is_empty())
        .or_else(|| user.username())
        .unwrap_or("Telegram user")
        .to_owned();
    let last_name = user.last_name().unwrap_or_default().to_owned();

    let _: tl::enums::Updates = client
        .invoke(&tl::functions::contacts::AddContact {
            add_phone_privacy_exception: false,
            id: input_user,
            first_name: first_name.clone(),
            last_name: last_name.clone(),
            phone: String::new(),
            note: None,
        })
        .await
        .map_err(|error| api_error("add Telegram contact", error))?;

    let user_id = peer_id_to_core(user.id());
    if let Some(peer_ref) = user
        .to_ref()
        .await
        .map_err(|error| CoreError::Backend(error.to_string()))?
    {
        remember_peer(peers, user_id, peer_ref).await;
    }
    contact_summary(
        user_id,
        &first_name,
        &last_name,
        user.username(),
        false,
        user.is_bot(),
        user.photo().map(|photo| photo.photo_id),
        true,
    )
}

/// Remove one saved Telegram contact by stable user ID.
pub(crate) async fn remove_contact(
    client: &Client,
    peers: &PeerRegistry,
    user_id: i64,
) -> tg_mobile_core::Result<()> {
    let saved_contacts = load_contact_book(client, peers).await?;
    if !saved_contacts
        .get(user_id)
        .is_some_and(|contact| contact.is_contact)
    {
        return Err(CoreError::InvalidInput(
            "Telegram contact was not found in the saved contacts".into(),
        ));
    }
    let peer_ref = find_peer(peers, user_id).await.ok_or_else(|| {
        CoreError::Backend("Telegram contact has no usable peer reference".into())
    })?;
    if peer_ref.id.kind() != grammers_client::session::types::PeerKind::User {
        return Err(CoreError::InvalidInput(
            "contact target is not a Telegram user".into(),
        ));
    }
    let peer = client
        .resolve_peer(peer_ref)
        .await
        .map_err(|error| api_error("resolve Telegram contact", error))?;
    let Peer::User(user) = peer else {
        return Err(CoreError::InvalidInput(
            "contact target did not resolve to a Telegram user".into(),
        ));
    };
    if peer_id_to_core(user.id()) != user_id {
        return Err(CoreError::InvalidInput(
            "resolved contact does not match the requested user ID".into(),
        ));
    }
    let tl::enums::User::User(raw_user) = &user.raw else {
        return Err(CoreError::InvalidInput(
            "deleted Telegram users cannot be removed as contacts".into(),
        ));
    };
    let Some(access_hash) = raw_user.access_hash else {
        return Err(CoreError::Backend(
            "Telegram did not provide access to the saved contact".into(),
        ));
    };
    client
        .invoke(&tl::functions::contacts::DeleteContacts {
            id: vec![tl::enums::InputUser::User(tl::types::InputUser {
                user_id: raw_user.id,
                access_hash,
            })],
        })
        .await
        .map_err(|error| api_error("remove Telegram contact", error))?;
    Ok(())
}

/// Load Telegram's contact snapshot, remember usable peer references for direct
/// conversation navigation, and return one stable-ID-ordered page.
pub(crate) async fn load_contacts(
    client: &Client,
    peers: &PeerRegistry,
    offset: usize,
    limit: usize,
) -> tg_mobile_core::Result<(usize, Vec<Contact>)> {
    if !(1..=MAX_CONTACT_PAGE_LIMIT).contains(&limit) {
        return Err(CoreError::InvalidInput(
            "contact page limit is invalid".into(),
        ));
    }

    let contacts = load_contact_book(client, peers).await?;
    let total = contacts.len();
    Ok((total, contacts.page(offset, limit)?))
}

async fn load_contact_book(
    client: &Client,
    peers: &PeerRegistry,
) -> tg_mobile_core::Result<ContactBook> {
    let response = client
        .invoke(&tl::functions::contacts::GetContacts { hash: 0 })
        .await
        .map_err(|error| api_error("load contacts", error))?;
    let tl::enums::contacts::Contacts::Contacts(response) = response else {
        return Err(CoreError::Backend(
            "Telegram returned an unchanged contact snapshot without a local baseline".into(),
        ));
    };

    let mutual_by_id = response
        .contacts
        .into_iter()
        .map(|contact| match contact {
            tl::enums::Contact::Contact(contact) => (contact.user_id, contact.mutual),
        })
        .collect::<BTreeMap<_, _>>();

    let mut contacts = ContactBook::default();
    for user in response.users {
        let peer = User::from_raw(client, user);
        let user_id = peer_id_to_core(peer.id());
        // Telegram's deleted-account stubs cannot resolve into a usable direct chat.
        if peer.deleted() {
            continue;
        }
        let Some(is_mutual) = mutual_by_id.get(&user_id).copied() else {
            continue;
        };

        let Some(peer_ref) = peer
            .to_ref()
            .await
            .map_err(|error| CoreError::Backend(error.to_string()))?
        else {
            // Without an authorized peer reference the row could not open a chat.
            continue;
        };
        remember_peer(peers, user_id, peer_ref).await;

        let contact = contact_summary(
            user_id,
            peer.first_name().unwrap_or_default(),
            peer.last_name().unwrap_or_default(),
            peer.username(),
            is_mutual,
            peer.is_bot(),
            peer.photo().map(|photo| photo.photo_id),
            true,
        )?;
        contacts.upsert(contact)?;
    }

    Ok(contacts)
}

/// Search Telegram's public username directory and the account's saved contacts.
/// Telegram excludes saved contacts from `contacts.search`, so merge local name and
/// username matches with public results before enforcing the requested result limit.
pub(crate) async fn search_contacts(
    client: &Client,
    peers: &PeerRegistry,
    query: &str,
    limit: usize,
) -> tg_mobile_core::Result<Vec<Contact>> {
    validate_contact_search(query, limit)?;
    let normalized_query = normalize_contact_search_query(query);
    let saved_contacts = load_contact_book(client, peers)
        .await?
        .all()
        .filter(|contact| contact_matches_query(contact, &normalized_query))
        .cloned()
        .collect::<Vec<_>>();

    let response = client
        .invoke(&tl::functions::contacts::Search {
            q: normalized_query,
            limit: limit as i32,
            bots: false,
            broadcasts: false,
        })
        .await
        .map_err(|error| api_error("search contacts", error))?;
    let tl::enums::contacts::Found::Found(found) = response else {
        return Err(CoreError::Backend(
            "Telegram returned an unsupported contacts search result".into(),
        ));
    };

    let mut result_ids = Vec::new();
    for peer in found.my_results.into_iter().chain(found.results) {
        if let tl::enums::Peer::User(peer) = peer {
            if !result_ids.contains(&peer.user_id) {
                result_ids.push(peer.user_id);
            }
        }
    }

    let mut users = found
        .users
        .into_iter()
        .map(|user| {
            let peer = User::from_raw(client, user);
            (peer_id_to_core(peer.id()), peer)
        })
        .collect::<Vec<_>>();
    let mut public_contacts = Vec::new();
    for user_id in result_ids {
        let Some(index) = users
            .iter()
            .position(|(candidate_id, _)| *candidate_id == user_id)
        else {
            continue;
        };
        let (_, peer) = users.remove(index);
        if peer.deleted() {
            continue;
        }
        let Some(peer_ref) = peer
            .to_ref()
            .await
            .map_err(|error| CoreError::Backend(error.to_string()))?
        else {
            continue;
        };
        remember_peer(peers, user_id, peer_ref).await;
        public_contacts.push(contact_summary(
            user_id,
            peer.first_name().unwrap_or_default(),
            peer.last_name().unwrap_or_default(),
            peer.username(),
            false,
            peer.is_bot(),
            peer.photo().map(|photo| photo.photo_id),
            false,
        )?);
    }

    Ok(merge_contact_search_results(
        saved_contacts,
        public_contacts,
        limit,
    ))
}

fn contact_matches_query(contact: &Contact, query: &str) -> bool {
    let query = query.to_lowercase();
    contact.display_name.to_lowercase().contains(&query)
        || contact
            .username
            .as_ref()
            .is_some_and(|username| username.to_lowercase().contains(&query))
}

fn merge_contact_search_results(
    saved_contacts: Vec<Contact>,
    public_contacts: Vec<Contact>,
    limit: usize,
) -> Vec<Contact> {
    let mut seen = HashSet::new();
    saved_contacts
        .into_iter()
        .chain(public_contacts)
        .filter(|contact| seen.insert(contact.user_id))
        .take(limit)
        .collect()
}

fn contact_summary(
    user_id: i64,
    first_name: &str,
    last_name: &str,
    username: Option<&str>,
    is_mutual: bool,
    is_bot: bool,
    avatar_photo_id: Option<i64>,
    is_contact: bool,
) -> tg_mobile_core::Result<Contact> {
    let display_name = [first_name.trim(), last_name.trim()]
        .into_iter()
        .filter(|part| !part.is_empty())
        .collect::<Vec<_>>()
        .join(" ");
    let display_name = if display_name.is_empty() {
        "Telegram user".to_owned()
    } else {
        display_name
    };
    Contact {
        user_id,
        display_name,
        username: username.map(str::to_owned),
        is_mutual,
        is_contact,
        is_bot,
        avatar_photo_id,
    }
    .normalized()
}

#[cfg(test)]
mod tests {
    use grammers_client::session::types::{PeerAuth, PeerId, PeerRef};

    use super::{contact_matches_query, contact_summary, merge_contact_search_results};

    #[test]
    fn saved_contact_search_matches_display_name_and_username() {
        let saved = contact_summary(
            42,
            "Ada",
            "Lovelace",
            Some("Ada_L"),
            true,
            false,
            None,
            true,
        )
        .unwrap();

        assert!(contact_matches_query(&saved, "ada"));
        assert!(contact_matches_query(&saved, "Lovelace"));
        assert!(contact_matches_query(&saved, "ada_l"));
        assert!(!contact_matches_query(&saved, "grace"));
    }

    #[test]
    fn contact_search_keeps_saved_identity_and_deduplicates_public_results() {
        let saved = contact_summary(
            42,
            "Ada",
            "Lovelace",
            Some("Ada_L"),
            true,
            false,
            None,
            true,
        )
        .unwrap();
        let duplicate_public = contact_summary(
            42,
            "Ada",
            "Lovelace",
            Some("Ada_L"),
            false,
            false,
            None,
            false,
        )
        .unwrap();
        let public = contact_summary(
            51,
            "Grace",
            "Hopper",
            Some("GraceH"),
            false,
            false,
            None,
            false,
        )
        .unwrap();

        let merged = merge_contact_search_results(vec![saved], vec![duplicate_public, public], 10);

        assert_eq!(merged.len(), 2);
        assert!(merged[0].is_contact);
        assert_eq!(merged[0].user_id, 42);
        assert_eq!(merged[1].user_id, 51);
        assert!(!merged[1].is_contact);
        assert_eq!(
            merge_contact_search_results(merged.clone(), Vec::new(), 1).len(),
            1
        );
    }

    #[test]
    fn maps_contact_identity_without_phone_data() {
        let contact = contact_summary(
            42,
            "Ada",
            "Lovelace",
            Some("Ada_L"),
            true,
            false,
            Some(9001),
            true,
        )
        .unwrap();
        assert_eq!(contact.user_id, 42);
        assert_eq!(contact.display_name, "Ada Lovelace");
        assert_eq!(contact.username.as_deref(), Some("ada_l"));
        assert!(contact.is_mutual);
        assert_eq!(contact.avatar_photo_id, Some(9001));
        let json = serde_json::to_value(contact).unwrap();
        assert!(json.get("phone").is_none());
    }

    #[test]
    fn missing_server_names_use_a_non_sensitive_fallback() {
        let contact = contact_summary(8, " ", "", None, false, true, None, true).unwrap();
        assert_eq!(contact.display_name, "Telegram user");
        assert_eq!(contact.user_id, 8);
        assert!(contact.is_bot);
    }

    #[test]
    fn server_search_result_is_marked_as_not_a_saved_contact() {
        let contact = contact_summary(
            42,
            "Ada",
            "Lovelace",
            Some("Ada_L"),
            false,
            false,
            None,
            false,
        )
        .unwrap();
        assert!(!contact.is_contact);
        assert_eq!(contact.username.as_deref(), Some("ada_l"));
    }

    #[tokio::test]
    async fn contact_navigation_uses_the_stable_user_id_key() {
        let registry = crate::chats::new_peer_registry();
        let reference = PeerRef {
            id: PeerId::user(42).unwrap(),
            auth: PeerAuth::default(),
        };
        crate::chats::remember_peer(&registry, 42, reference).await;
        let found = crate::chats::find_peer(&registry, 42).await.unwrap();
        assert_eq!(found, reference);
        assert!(crate::chats::find_peer(&registry, 43).await.is_none());
    }
}
