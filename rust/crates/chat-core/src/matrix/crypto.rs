use matrix_sdk::encryption::recovery::RecoveryState;

use crate::error::{ChatError, ChatResult};

use super::LiveMatrixSession;

impl LiveMatrixSession {
    /// Returns the current E2EE recovery/key-backup state (`Enabled`, `Disabled`, `Incomplete`, `Unknown`).
    pub fn e2ee_recovery_state(&self) -> String {
        match self.client.encryption().recovery().state() {
            RecoveryState::Enabled => "Enabled".to_string(),
            RecoveryState::Disabled => "Disabled".to_string(),
            RecoveryState::Incomplete => "Incomplete".to_string(),
            RecoveryState::Unknown => "Unknown".to_string(),
        }
    }

    /// Enables Matrix SSSS + Megolm room key backup and returns the recovery key so other devices
    /// can decrypt all historical E2EE messages seamlessly.
    pub async fn enable_e2ee_recovery(&self) -> ChatResult<String> {
        let recovery_key = self
            .client
            .encryption()
            .recovery()
            .enable()
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to enable E2EE recovery: {e}")))?;
        Ok(recovery_key)
    }

    /// Recovers E2EE cross-signing identity and Megolm room keys using a recovery key or passphrase.
    pub async fn recover_e2ee(&self, recovery_key: &str) -> ChatResult<()> {
        self.client
            .encryption()
            .recovery()
            .recover(recovery_key)
            .await
            .map_err(|e| ChatError::Protocol(format!("E2EE recovery failed: {e}")))?;
        Ok(())
    }
}
