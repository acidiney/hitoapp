mod access;
mod account_data;
mod accounts;
mod avatar;
mod credentials;
mod deletion;
mod display_name;
mod locks;
mod open_sessions;
mod password;
mod pins;
mod recovery;
mod sessions;
pub(crate) use recovery::recover_administrator_on;
pub(crate) use sessions::is_hidden;
mod setup;
mod types;

use crate::store::Store;

pub const SESSION_SECONDS: i64 = 2_592_000;
pub(crate) use access::{
    library_access, personal_library, recording_access, recording_readers, shared_library,
};
pub use avatar::{AvatarImage, MAX_AVATAR_UPLOAD_BYTES};
pub use types::{
    AccountDeletion, AccountSummary, Actor, AuthSession, ChangePassword, Credentials,
    DeleteAccount, DeleteOwnAccount, Library, LockStatus, RemovePin, SessionInfo, SessionsRevoked,
    SetPin, Unlock, UpdateDisplayName, User,
};

#[derive(Clone)]
pub struct Identity {
    pub(crate) store: Store,
    pub(crate) replicas: crate::Replicas,
    pub(crate) catalog_replication: crate::CatalogReplication,
    pub(crate) password_attempts: password::PasswordAttempts,
    pub(crate) seen_attempts: sessions::SeenAttempts,
    pub(crate) changes: crate::changes::ChangeHub,
}
