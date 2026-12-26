use tg_mobile_core::{
    decode_command, encode_event, CoreCommand, CoreError, CoreEvent, SecretInviteLink,
};

#[test]
fn export_and_revoke_commands_round_trip_and_validate() {
    let export = CoreCommand::ExportChatInviteLink { chat_id: -42 };
    assert_eq!(export.kind(), "export_chat_invite_link");
    assert!(export.validate().is_ok());
    assert_eq!(
        decode_command(&serde_json::to_string(&export).unwrap()).unwrap(),
        export
    );

    let revoke = CoreCommand::RevokeChatInviteLink {
        chat_id: -42,
        link: SecretInviteLink::new("https://t.me/+secret"),
    };
    assert_eq!(revoke.kind(), "revoke_chat_invite_link");
    assert!(revoke.validate().is_ok());
    assert_eq!(
        decode_command(&serde_json::to_string(&revoke).unwrap()).unwrap(),
        revoke
    );
    assert!(!format!("{revoke:?}").contains("https://t.me/+secret"));
}

#[test]
fn invite_link_commands_reject_invalid_targets_without_echoing_secret() {
    let invalid_chat = CoreCommand::ExportChatInviteLink { chat_id: 0 };
    assert!(matches!(
        invalid_chat.validate(),
        Err(CoreError::InvalidInput(_))
    ));

    let empty_link = CoreCommand::RevokeChatInviteLink {
        chat_id: -42,
        link: SecretInviteLink::new("  "),
    };
    assert!(matches!(
        empty_link.validate(),
        Err(CoreError::InvalidInput(_))
    ));

    let invalid_chat = CoreCommand::RevokeChatInviteLink {
        chat_id: 0,
        link: SecretInviteLink::new("https://t.me/+secret"),
    };
    let error = invalid_chat.validate().unwrap_err().to_string();
    assert!(!error.contains("https://t.me/+secret"));
}

#[test]
fn invite_link_results_are_transient_wire_events_and_debug_redacts_secret() {
    let exported = CoreEvent::ChatInviteLinkExported {
        chat_id: -42,
        link: SecretInviteLink::new("https://t.me/+secret"),
    };
    assert_eq!(exported.kind(), "chat_invite_link_exported");
    assert!(exported.is_transient());
    let json = encode_event(&exported).unwrap();
    assert!(json.contains("https://t.me/+secret"));
    let decoded: CoreEvent = serde_json::from_str(&json).unwrap();
    assert_eq!(decoded, exported);
    assert!(!format!("{exported:?}").contains("https://t.me/+secret"));

    let revoked = CoreEvent::ChatInviteLinkRevoked { chat_id: -42 };
    assert_eq!(revoked.kind(), "chat_invite_link_revoked");
    assert!(revoked.is_transient());
    assert_eq!(
        serde_json::from_str::<CoreEvent>(&encode_event(&revoked).unwrap()).unwrap(),
        revoked
    );
}
