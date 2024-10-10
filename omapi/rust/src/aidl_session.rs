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
    ISecureElementChannel::ISecureElementChannel,
    ISecureElementListener::ISecureElementListener,
    ISecureElementSession::{BnSecureElementSession, ISecureElementSession},
};
use binder::{BinderFeatures, Result, Status, Strong, ThreadState};
use log::debug;

use crate::{
    aidl_channel::{close_on_ioerror, AidlChannel},
    terminal::{ChannelId, SessionId, Terminal},
    utils::TraceResult,
};

#[derive(Debug)]
pub struct AidlSession {
    reader: Arc<RwLock<Terminal>>,
    id: SessionId,
}

impl AidlSession {
    pub fn new_native_binder(
        reader: Arc<RwLock<Terminal>>,
        id: SessionId,
    ) -> Strong<dyn ISecureElementSession> {
        BnSecureElementSession::new_binder(AidlSession { reader, id }, BinderFeatures::default())
    }

    fn open_basic_channel(&self, aid: Option<&[u8]>, p2: i8) -> Result<Option<ChannelId>> {
        // This method exists primarily to ensure the write lock is released before we go on to
        // build the AidlChannel from the result.
        self.reader.write().unwrap().open_basic_channel(self.id, aid, p2)
    }

    fn open_logical_channel(&self, aid: Option<&[u8]>, p2: i8) -> Result<Option<ChannelId>> {
        // This method exists primarily to ensure the write lock is released before we go on to
        // build the AidlChannel from the result.
        self.reader.write().unwrap().open_logical_channel(Some(self.id), aid, p2)
    }
}

impl Drop for AidlSession {
    fn drop(&mut self) {
        if !self.isClosed().unwrap_or(false) {
            let _ = self.close();
        }
    }
}

/// SAFETY:
/// [`AidlSession`] contains nothing but an [`Arc<RwLock<Terminal>>`] and an immutable primitive.
///
/// This is necessary because [`Terminal`] is not [`Send`], due to the contained [`SystemServices`].
unsafe impl Send for AidlSession {}

/// SAFETY:
/// [`AidlSession`] contains nothing but an [`Arc<RwLock<Terminal>>`] and an immutable primitive.
///
/// This is necessary because [`Terminal`] is not [`Sync`], due to the contained [`SystemServices`].
unsafe impl Sync for AidlSession {}

impl binder::Interface for AidlSession {}

#[allow(non_snake_case)]
impl ISecureElementSession for AidlSession {
    fn getAtr(&self) -> Result<Option<Vec<u8>>> {
        debug!(
            "ISecureElementSession::getAtr called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );
        self.reader.read().unwrap().get_atr().trace("getAtr")
    }

    fn close(&self) -> Result<()> {
        debug!(
            "ISecureElementSession::close called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );
        self.reader.write().unwrap().close_session(self.id, /* send_select */ true);
        Ok(()).trace("close")
    }

    fn closeChannels(&self) -> Result<()> {
        debug!(
            "ISecureElementSession::closeChannels called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );

        self.reader.write().unwrap().close_session_channels(self.id, /* send_select */ true);
        Ok(()).trace("closeChannels")
    }

    fn isClosed(&self) -> Result<bool> {
        debug!(
            "ISecureElementSession::isClosed called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );
        Ok(self.reader.read().unwrap().is_session_closed(self.id)).trace("isClosed")
    }

    fn openBasicChannel(
        &self,
        aid: Option<&[u8]>,
        p2: i8,
        _listener: &Strong<dyn ISecureElementListener>,
    ) -> Result<Option<Strong<dyn ISecureElementChannel>>> {
        debug!(
            "ISecureElementSession::openBasicChannel called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );
        create_aidl_channel(self.reader.clone(), self.open_basic_channel(aid, p2))
            .trace("openBasicChannel")
    }

    fn openLogicalChannel(
        &self,
        aid: Option<&[u8]>,
        p2: i8,
        _listener: &Strong<dyn ISecureElementListener>,
    ) -> Result<Option<Strong<dyn ISecureElementChannel>>> {
        debug!(
            "ISecureElementSession::openLogicalChannel called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );
        create_aidl_channel(self.reader.clone(), self.open_logical_channel(aid, p2))
            .trace("openLogicalChannel")
    }
}

fn create_aidl_channel(
    reader: Arc<RwLock<Terminal>>,
    maybe_channel_id: Result<Option<ChannelId>>,
) -> Result<Option<Strong<dyn ISecureElementChannel>>> {
    maybe_channel_id //
        .map_err(|err: Status| close_on_ioerror(&reader, err))
        .map(|id: Option<ChannelId>| {
            id.map(|id: ChannelId| AidlChannel::new_native_binder(reader, id))
        })
}
