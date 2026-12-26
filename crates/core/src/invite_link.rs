use serde::{Deserialize, Serialize};

/// A Telegram invite link. Treat this value as a bearer secret.
///
/// The value is intentionally redacted from debug output. It is serialized only
/// when crossing the explicit command/event JSON wire; callers must not persist it.
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(transparent)]
pub struct SecretInviteLink(String);

impl SecretInviteLink {
    /// Wraps a link returned by Telegram or supplied for revocation.
    pub fn new(value: impl Into<String>) -> Self {
        Self(value.into())
    }

    /// Returns the raw link for an explicit user-facing action such as copy/share.
    pub fn as_str(&self) -> &str {
        &self.0
    }
}

impl std::fmt::Debug for SecretInviteLink {
    fn fmt(&self, formatter: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        formatter.write_str("SecretInviteLink([REDACTED])")
    }
}
