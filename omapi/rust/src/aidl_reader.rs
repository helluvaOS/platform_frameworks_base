// Copyright 2024, The Android Open Source Project
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

use std::sync::{Arc, RwLock};

use android_se_omapi::aidl::android::se::omapi::{
    ISecureElementReader::{BnSecureElementReader, ISecureElementReader},
    ISecureElementSession::ISecureElementSession,
};
use binder::{BinderFeatures, Result, Strong, ThreadState};
use log::{debug, trace};

use crate::{
    aidl_session::AidlSession, system_services::SystemServices, terminal::Terminal,
    utils::TraceResult,
};

pub struct AidlReader {
    terminal: Arc<RwLock<Terminal>>,
}

#[allow(unused_variables)]
impl AidlReader {
    pub fn new_native_binder(
        name: &str,
        wait: bool,
        system_services: Arc<dyn SystemServices>,
    ) -> Result<Strong<dyn ISecureElementReader>> {
        let terminal = new_terminal(name, wait, system_services)?;
        Ok(BnSecureElementReader::new_binder(AidlReader { terminal }, BinderFeatures::default()))
    }

    #[cfg(test)]
    pub fn new_native_binder_for_test(
        name: &str,
        wait: bool,
        system_services: Arc<dyn SystemServices>,
    ) -> Result<(AidlReader, Strong<dyn ISecureElementReader>)> {
        let terminal = new_terminal(name, wait, system_services)?;
        Ok((
            AidlReader { terminal: terminal.clone() },
            BnSecureElementReader::new_binder(AidlReader { terminal }, BinderFeatures::default()),
        ))
    }

    #[cfg(test)]
    pub fn get_open_sessions(&self) -> crate::terminal::SessionMap {
        self.terminal.read().unwrap().get_open_sessions()
    }
}

fn new_terminal(
    name: &str,
    wait: bool,
    system_services: Arc<dyn SystemServices>,
) -> Result<Arc<RwLock<Terminal>>> {
    let terminal = Terminal::new(name, wait, system_services)?;

    #[allow(clippy::arc_with_non_send_sync)]
    let terminal_arc = Arc::new(RwLock::new(terminal));

    debug!("Initializing SE {name}");
    Terminal::initialize(&terminal_arc)?;
    debug!("SE {name} initialized, callback established");

    Ok(terminal_arc)
}

/// SAFETY: [`AidlReader`] contains nothing but an [`Arc<RwLock<Terminal>>`]
///
/// The manual marker trait is necessary because [`Terminal`] is not [`Send`], due to the
/// contained [`SystemServices`], and it doesn't make sense to make that threadsafe when this
/// already is.
unsafe impl Send for AidlReader {}

// SAFETY:
/// [`AidlReader`] contains nothing but an [`Arc<RwLock<Terminal>>`]
///
/// This is necessary because [`Terminal`] is not [`Sync`], due to the contained [`SystemServices`].
unsafe impl Sync for AidlReader {}

impl binder::Interface for AidlReader {}

#[allow(non_snake_case)]
impl ISecureElementReader for AidlReader {
    fn isSecureElementPresent(&self) -> Result<bool> {
        trace!(
            "ISecureElementReader::isSecureElementPresent called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid(),
        );
        self.terminal.read().unwrap().is_secure_element_present().trace("isSecureElementPresent")
    }

    fn openSession(&self) -> Result<Strong<dyn ISecureElementSession>> {
        trace!(
            "ISecureElementReader::openSession called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid(),
        );
        let session_id = self.terminal.write().unwrap().open_session()?;
        Ok(AidlSession::new_native_binder(self.terminal.clone(), session_id)).trace("openSession")
    }

    fn closeSessions(&self) -> Result<()> {
        trace!(
            "ISecureElementReader::closeSessions called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid(),
        );
        self.terminal.write().unwrap().close_sessions(/* send_select */ true);
        Ok(())
    }

    fn reset(&self) -> Result<bool> {
        trace!(
            "ISecureElementReader::reset called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid(),
        );
        self.terminal.read().unwrap().reset().trace("reset")
    }
}

impl Drop for AidlReader {
    fn drop(&mut self) {
        let _ = self.closeSessions();
    }
}
