use std::collections::HashMap;

use matrix_sdk::ruma::api::client::uiaa::{self, AuthType};
use matrix_sdk::ruma::{DeviceId, OwnedDeviceId};

use crate::error::{ChatError, ChatResult};

use super::LiveMatrixSession;

const MAX_DEVICE_DISPLAY_NAME_LEN: usize = 120;

/// Signed-in Matrix device belonging to the current account.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AccountDevice {
    pub device_id: String,
    pub display_name: String,
    pub last_seen_ip: Option<String>,
    pub last_seen_ts_ms: Option<i64>,
    pub is_current: bool,
    pub is_verified: bool,
}

/// Result of attempting to remotely sign out a device via Matrix UIAA.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DeleteDeviceOutcome {
    Deleted,
    NeedsPasswordAuth,
}

impl LiveMatrixSession {
    /// Lists all signed-in devices for the current Matrix account with their
    /// cross-signing verification status, current device first then newest activity.
    pub async fn list_devices(&self) -> ChatResult<Vec<AccountDevice>> {
        let own_uid = self
            .client
            .user_id()
            .ok_or(ChatError::NotAuthenticated)?
            .to_owned();
        let current_device_id = self
            .client
            .device_id()
            .map(DeviceId::as_str)
            .unwrap_or_default()
            .to_string();

        let response = self
            .client
            .devices()
            .await
            .map_err(|e| ChatError::Network(format!("couldn't load signed-in devices: {e}")))?;

        let mut verified_by_id: HashMap<String, bool> = HashMap::new();
        if let Ok(user_devices) = self.client.encryption().get_user_devices(&own_uid).await {
            for dev in user_devices.devices() {
                verified_by_id.insert(dev.device_id().to_string(), dev.is_verified());
            }
        }

        let mut devices: Vec<AccountDevice> = response
            .devices
            .into_iter()
            .map(|d| {
                let id = d.device_id.to_string();
                let is_current = !current_device_id.is_empty() && id == current_device_id;
                let is_verified = if is_current {
                    matches!(
                        self.client.encryption().verification_state().get(),
                        matrix_sdk::encryption::VerificationState::Verified
                    ) || verified_by_id.get(&id).copied().unwrap_or(false)
                } else {
                    verified_by_id.get(&id).copied().unwrap_or(false)
                };
                let display_name = d
                    .display_name
                    .as_deref()
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .map_or_else(|| id.clone(), ToString::to_string);
                let last_seen_ts_ms = d.last_seen_ts.map(|ts| i64::from(ts.get()));
                let last_seen_ip = d
                    .last_seen_ip
                    .as_deref()
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .map(ToString::to_string);

                AccountDevice {
                    device_id: id,
                    display_name,
                    last_seen_ip,
                    last_seen_ts_ms,
                    is_current,
                    is_verified,
                }
            })
            .collect();

        sort_account_devices(&mut devices);
        Ok(devices)
    }

    /// Renames one of the current account's devices.
    pub async fn rename_device(&self, device_id: &str, display_name: &str) -> ChatResult<()> {
        let clean_id = device_id.trim();
        let clean_name = sanitize_device_display_name(display_name)?;
        if clean_id.is_empty() {
            return Err(ChatError::InvalidAddress("device id is empty".to_string()));
        }
        let owned_id: OwnedDeviceId = clean_id.into();
        self.client
            .rename_device(&owned_id, &clean_name)
            .await
            .map_err(|e| ChatError::Protocol(format!("couldn't rename device: {e}")))?;
        Ok(())
    }

    /// Remotely signs out another device belonging to the current account.
    ///
    /// Refuses to remove the currently active device (use Sign Out instead). If the homeserver
    /// requires interactive authentication (UIAA `m.login.password`) and no password was provided,
    /// returns `DeleteDeviceOutcome::NeedsPasswordAuth` so the UI can prompt cleanly.
    pub async fn delete_device(
        &self,
        device_id: &str,
        password: Option<&str>,
    ) -> ChatResult<DeleteDeviceOutcome> {
        let clean_id = device_id.trim();
        if clean_id.is_empty() {
            return Err(ChatError::InvalidAddress("device id is empty".to_string()));
        }
        if self
            .client
            .device_id()
            .is_some_and(|cur| cur.as_str() == clean_id)
        {
            return Err(ChatError::Protocol(
                "Use Sign out in Settings to remove this phone".to_string(),
            ));
        }

        let target: OwnedDeviceId = clean_id.into();
        match self.client.delete_devices(std::slice::from_ref(&target), None).await {
            Ok(_) => Ok(DeleteDeviceOutcome::Deleted),
            Err(err) => {
                let Some(uiaa_info) = err.as_uiaa_response() else {
                    return Err(ChatError::Protocol(format!(
                        "couldn't sign out device: {err}"
                    )));
                };

                let supports_dummy = uiaa_info
                    .flows
                    .iter()
                    .any(|f| f.stages.len() == 1 && f.stages[0] == AuthType::Dummy);
                if supports_dummy {
                    let mut dummy = uiaa::Dummy::new();
                    dummy.session.clone_from(&uiaa_info.session);
                    self.client
                        .delete_devices(
                            std::slice::from_ref(&target),
                            Some(uiaa::AuthData::Dummy(dummy)),
                        )
                        .await
                        .map_err(|e| ChatError::Protocol(format!("couldn't sign out device: {e}")))?;
                    return Ok(DeleteDeviceOutcome::Deleted);
                }

                let supports_password = uiaa_info
                    .flows
                    .iter()
                    .any(|f| f.stages.len() == 1 && f.stages[0] == AuthType::Password);
                if !supports_password {
                    return Err(ChatError::Protocol(
                        "Your server requires browser re-authentication to remove this device"
                            .to_string(),
                    ));
                }

                let Some(pw) = password.filter(|p| !p.is_empty()) else {
                    return Ok(DeleteDeviceOutcome::NeedsPasswordAuth);
                };

                let own_uid = self
                    .client
                    .user_id()
                    .ok_or(ChatError::NotAuthenticated)?
                    .to_string();
                let mut pw_auth = uiaa::Password::new(
                    uiaa::UserIdentifier::Matrix(uiaa::MatrixUserIdentifier::new(own_uid)),
                    pw.to_string(),
                );
                pw_auth.session.clone_from(&uiaa_info.session);

                self.client
                    .delete_devices(
                        std::slice::from_ref(&target),
                        Some(uiaa::AuthData::Password(pw_auth)),
                    )
                    .await
                    .map_err(|e| {
                        if let Some(next_uiaa) = e.as_uiaa_response() {
                            if next_uiaa.completed.contains(&AuthType::Password) {
                                ChatError::Protocol(
                                    "Your server requires an extra sign-in step to remove this device"
                                        .to_string(),
                                )
                            } else {
                                ChatError::AuthFailed("Incorrect password".to_string())
                            }
                        } else {
                            ChatError::Protocol(format!("couldn't sign out device: {e}"))
                        }
                    })?;
                Ok(DeleteDeviceOutcome::Deleted)
            }
        }
    }
}

fn sanitize_device_display_name(raw: &str) -> ChatResult<String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err(ChatError::InvalidAddress(
            "Device name cannot be empty".to_string(),
        ));
    }
    Ok(trimmed.chars().take(MAX_DEVICE_DISPLAY_NAME_LEN).collect())
}

fn sort_account_devices(devices: &mut [AccountDevice]) {
    devices.sort_by(|a, b| {
        b.is_current
            .cmp(&a.is_current)
            .then_with(|| b.last_seen_ts_ms.cmp(&a.last_seen_ts_ms))
            .then_with(|| a.device_id.cmp(&b.device_id))
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sorts_current_device_first_then_newest_activity() {
        let mut list = vec![
            AccountDevice {
                device_id: "OLD".to_string(),
                display_name: "Old phone".to_string(),
                last_seen_ip: None,
                last_seen_ts_ms: Some(1_000),
                is_current: false,
                is_verified: false,
            },
            AccountDevice {
                device_id: "CUR".to_string(),
                display_name: "This phone".to_string(),
                last_seen_ip: None,
                last_seen_ts_ms: Some(500),
                is_current: true,
                is_verified: true,
            },
            AccountDevice {
                device_id: "NEW".to_string(),
                display_name: "Laptop".to_string(),
                last_seen_ip: None,
                last_seen_ts_ms: Some(2_000),
                is_current: false,
                is_verified: true,
            },
        ];
        sort_account_devices(&mut list);
        assert_eq!(list[0].device_id, "CUR");
        assert_eq!(list[1].device_id, "NEW");
        assert_eq!(list[2].device_id, "OLD");
    }

    #[test]
    fn rejects_empty_device_display_name() {
        assert!(sanitize_device_display_name("   ").is_err());
        assert_eq!(
            sanitize_device_display_name("  Pixel 9  ").ok().as_deref(),
            Some("Pixel 9")
        );
    }
}
