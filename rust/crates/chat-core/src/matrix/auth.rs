use std::path::{Path, PathBuf};

use matrix_sdk::Client;
use matrix_sdk::authentication::oauth::registration::{
    ApplicationType, ClientMetadata, Localized, OAuthGrantType,
};
use matrix_sdk::authentication::oauth::{ClientRegistrationData, CsrfToken};
use matrix_sdk::ruma::api::client::account::register::v3::Request as RegisterRequest;
use matrix_sdk::ruma::api::client::uiaa::{AuthData, AuthType, Dummy, RegistrationToken, UiaaInfo};
use matrix_sdk::ruma::serde::Raw;
use url::Url;

use crate::error::{ChatError, ChatResult};

use super::{LiveMatrixSession, build_client, resolve_homeserver_url, validate_remote_http_url};

const MISHMISH_CLIENT_URI: &str = "https://mishmi.sh";
const MISHMISH_CLIENT_NAME: &str = "Mishmish";

/// Active OAuth 2.0 / OIDC (`MSC3861`) authorization flow holding the PKCE verifier and CSRF state
/// inside `matrix-sdk`'s `Client` until the browser redirects back to `redirect_uri`.
pub struct PendingOidcLogin {
    client: Client,
    data_dir: PathBuf,
    media_cache_dir: PathBuf,
    redirect_uri: Url,
    auth_url: String,
    state: CsrfToken,
}

impl std::fmt::Debug for PendingOidcLogin {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("PendingOidcLogin")
            .field("homeserver", &self.client.homeserver().as_str())
            .finish_non_exhaustive()
    }
}

impl PendingOidcLogin {
    /// Initiates a standard Matrix 2.0 OAuth 2.0 / OIDC Authorization Code + PKCE login flow
    /// against `homeserver_url` (supporting dynamic client registration per RFC 7591).
    pub async fn start(
        homeserver_url: &str,
        redirect_uri: &str,
        data_dir: &Path,
        passphrase: Option<&str>,
    ) -> ChatResult<Self> {
        let parsed_redirect = Url::parse(redirect_uri.trim())
            .map_err(|e| ChatError::InvalidAddress(format!("invalid redirect URI: {e}")))?;
        let client_uri = Url::parse(MISHMISH_CLIENT_URI)
            .map_err(|e| ChatError::Protocol(format!("invalid client URI: {e}")))?;

        let resolved_url = resolve_homeserver_url(homeserver_url).await?;
        let (client, media_cache_dir) = build_client(&resolved_url, data_dir, passphrase).await?;

        let mut metadata = ClientMetadata::new(
            ApplicationType::Native,
            vec![OAuthGrantType::AuthorizationCode {
                redirect_uris: vec![parsed_redirect.clone()],
            }],
            Localized::new(client_uri, []),
        );
        metadata.client_name = Some(Localized::new(MISHMISH_CLIENT_NAME.to_string(), []));

        let raw_metadata = Raw::new(&metadata)
            .map_err(|e| ChatError::Protocol(format!("failed to encode OAuth metadata: {e}")))?;
        let registration_data = ClientRegistrationData::from(raw_metadata);

        let auth_data = client
            .oauth()
            .login(parsed_redirect.clone(), None, Some(registration_data), None)
            .build()
            .await
            .map_err(|e| ChatError::AuthFailed(format!("Browser sign-in unavailable: {e}")))?;

        // Fail closed: validate server-provided authorization URL scheme directly (never prepend https://)
        if validate_remote_http_url(&auth_data.url).is_err() {
            client.oauth().abort_login(&auth_data.state).await;
            return Err(ChatError::AuthFailed(
                "Server returned an unsupported sign-in URL".to_string(),
            ));
        }

        Ok(Self {
            client,
            data_dir: data_dir.to_path_buf(),
            media_cache_dir,
            redirect_uri: parsed_redirect,
            auth_url: auth_data.url.to_string(),
            state: auth_data.state,
        })
    }

    pub fn auth_url(&self) -> &str {
        &self.auth_url
    }

    /// Returns `true` iff `callback_url` matches the expected redirect URI (`scheme`, `host`, `path`)
    /// AND carries the exact CSRF `state` for this active flow (compared in constant time).
    /// Prevents spoofed local `ACTION_VIEW` deep links from aborting an active browser sign-in.
    pub fn matches_callback(&self, callback_url: &str) -> bool {
        let Ok(parsed) = Url::parse(callback_url.trim()) else {
            return false;
        };
        if !parsed.scheme().eq_ignore_ascii_case(self.redirect_uri.scheme())
            || parsed.host_str() != self.redirect_uri.host_str()
            || parsed.port() != self.redirect_uri.port()
            || parsed.path() != self.redirect_uri.path()
            || !parsed.username().is_empty()
            || parsed.password().is_some()
        {
            return false;
        }
        let Some(callback_state) = parsed
            .query_pairs()
            .find_map(|(k, v)| (k == "state").then(|| v.into_owned()))
        else {
            return false;
        };
        constant_time_eq(callback_state.as_bytes(), self.state.secret().as_bytes())
    }

    /// Completes the OIDC flow using the full redirect callback URL received from the browser.
    pub async fn finish(self, callback_url: &str) -> ChatResult<LiveMatrixSession> {
        let parsed = Url::parse(callback_url.trim())
            .map_err(|e| ChatError::AuthFailed(format!("invalid sign-in callback URL: {e}")))?;
        self.client
            .oauth()
            .finish_login(parsed.into())
            .await
            .map_err(|e| ChatError::AuthFailed(format!("Browser sign-in failed: {e}")))?;
        LiveMatrixSession::from_authenticated_client(
            self.client,
            &self.data_dir,
            self.media_cache_dir,
        )
        .await
    }

    pub async fn abort(&self) {
        self.client.oauth().abort_login(&self.state).await;
    }
}

fn constant_time_eq(a: &[u8], b: &[u8]) -> bool {
    if a.len() != b.len() {
        return false;
    }
    let mut diff = 0_u8;
    for (&x, &y) in a.iter().zip(b.iter()) {
        diff |= x ^ y;
    }
    diff == 0
}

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
