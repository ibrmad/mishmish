use std::path::Path;

use matrix_sdk::ruma::api::client::account::register::v3::Request as RegisterRequest;
use matrix_sdk::ruma::api::client::uiaa::{AuthData, AuthType, Dummy, RegistrationToken, UiaaInfo};

use crate::error::{ChatError, ChatResult};

use super::{LiveMatrixSession, build_client, resolve_homeserver_url};

impl LiveMatrixSession {
    /// Creates a new Matrix account using standard UIAA registration (supporting
    /// `m.login.registration_token` invite codes and `m.login.dummy` stages), then
    /// initializes the encrypted SQLite store and `SyncService`.
    pub async fn register_with_token(
        homeserver_url: &str,
        username: &str,
        password: &str,
        invite_token: &str,
        data_dir: &Path,
        passphrase: Option<&str>,
    ) -> ChatResult<Self> {
        let clean_user = username.trim().trim_start_matches('@');
        let localpart = clean_user.split(':').next().unwrap_or("").trim();
        if localpart.is_empty() {
            return Err(ChatError::InvalidAddress("Username cannot be empty".to_string()));
        }
        if password.len() < 8 {
            return Err(ChatError::AuthFailed(
                "Password must be at least 8 characters".to_string(),
            ));
        }

        let resolved_url = resolve_homeserver_url(homeserver_url).await?;
        let (client, media_cache_dir) = build_client(&resolved_url, data_dir, passphrase).await?;

        let clean_token = invite_token.trim();
        let mut next_auth: Option<AuthData> = None;

        for _ in 0..4 {
            let mut req = RegisterRequest::new();
            req.username = Some(localpart.to_string());
            req.password = Some(password.to_string());
            req.initial_device_display_name = Some("Mishmish Android".to_string());
            req.inhibit_login = false;
            req.auth = next_auth.take();

            match client.matrix_auth().register(req).await {
                Ok(_) => {
                    return Self::from_authenticated_client(client, data_dir, media_cache_dir).await;
                }
                Err(err) => {
                    if let Some(uiaa) = err.as_uiaa_response() {
                        next_auth = Some(next_uiaa_stage(uiaa, clean_token)?);
                    } else {
                        return Err(map_registration_error(&err.to_string()));
                    }
                }
            }
        }

        Err(ChatError::AuthFailed(
            "Registration did not complete after authentication steps".to_string(),
        ))
    }
}

fn next_uiaa_stage(uiaa: &UiaaInfo, invite_token: &str) -> ChatResult<AuthData> {
    if let Some(auth_err) = &uiaa.auth_error {
        let kind_dbg = format!("{:?}", auth_err.kind);
        let msg = auth_err.message.trim();
        if kind_dbg.contains("Unauthorized")
            || msg.to_ascii_lowercase().contains("token")
            || msg.to_ascii_lowercase().contains("invalid")
        {
            return Err(ChatError::AuthFailed(
                "Invalid or expired invite code".to_string(),
            ));
        }
        return Err(ChatError::AuthFailed(if msg.is_empty() {
            kind_dbg
        } else {
            msg.to_string()
        }));
    }

    let session = uiaa.session.clone();

    // Find a supported flow whose remaining stages are only RegistrationToken and/or Dummy
    for flow in &uiaa.flows {
        let supported = flow
            .stages
            .iter()
            .all(|s| matches!(s, AuthType::RegistrationToken | AuthType::Dummy));
        if !supported {
            continue;
        }
        for stage in &flow.stages {
            if uiaa.completed.contains(stage) {
                continue;
            }
            match stage {
                AuthType::RegistrationToken => {
                    if invite_token.is_empty() {
                        return Err(ChatError::AuthFailed(
                            "This server requires an invite code to create an account".to_string(),
                        ));
                    }
                    let mut token_auth = RegistrationToken::new(invite_token.to_string());
                    token_auth.session = session;
                    return Ok(AuthData::RegistrationToken(token_auth));
                }
                AuthType::Dummy => {
                    let mut dummy_auth = Dummy::new();
                    dummy_auth.session = session;
                    return Ok(AuthData::Dummy(dummy_auth));
                }
                _ => {}
            }
        }
    }

    Err(ChatError::AuthFailed(
        "This server requires an extra signup step (such as CAPTCHA or email) not supported in-app"
            .to_string(),
    ))
}

fn map_registration_error(raw: &str) -> ChatError {
    let upper = raw.to_ascii_uppercase();
    if upper.contains("M_USER_IN_USE") {
        ChatError::AuthFailed("That username is already taken".to_string())
    } else if upper.contains("M_INVALID_USERNAME") || upper.contains("M_EXCLUSIVE") {
        ChatError::AuthFailed("Username contains invalid or reserved characters".to_string())
    } else if upper.contains("M_WEAK_PASSWORD") {
        ChatError::AuthFailed("Please choose a stronger password".to_string())
    } else if upper.contains("M_FORBIDDEN") {
        ChatError::AuthFailed("Signups are disabled on this server".to_string())
    } else {
        ChatError::AuthFailed(raw.to_string())
    }
}
