use tg_mobile_core::{decode_command, encode_event, Contact, CoreCommand, CoreEvent, CoreState};

fn contact(user_id: i64) -> Contact {
    Contact {
        user_id,
        display_name: format!("Contact {user_id}"),
        username: None,
        is_mutual: false,
        is_contact: true,
        is_bot: false,
        avatar_photo_id: None,
    }
}

#[test]
fn remove_contact_validates_and_round_trips_on_wire() {
    let command = CoreCommand::RemoveContact { user_id: 42 };
    assert_eq!(command.kind(), "remove_contact");
    assert!(command.validate().is_ok());
    assert_eq!(
        decode_command(&serde_json::to_string(&command).unwrap()).unwrap(),
        command
    );
    assert!(CoreCommand::RemoveContact { user_id: 0 }
        .validate()
        .is_err());
    assert!(CoreCommand::RemoveContact { user_id: -1 }
        .validate()
        .is_err());
}

#[test]
fn contact_removed_event_updates_saved_contact_snapshot() {
    let mut state = CoreState::default();
    state.contacts.upsert(contact(42)).unwrap();
    state.contacts.upsert(contact(51)).unwrap();

    let event = CoreEvent::ContactRemoved { user_id: 42 };
    assert!(encode_event(&event).unwrap().contains("contact_removed"));
    state.reduce(&event);

    assert!(state.contacts.get(42).is_none());
    assert!(state.contacts.get(51).is_some());
}
