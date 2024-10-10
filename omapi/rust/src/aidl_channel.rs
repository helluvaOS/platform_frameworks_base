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

use android_se_omapi::aidl::android::se::omapi::ISecureElementChannel::{
    BnSecureElementChannel, ISecureElementChannel,
};
use binder::{
    BinderFeatures, ExceptionCode::SERVICE_SPECIFIC, Result, Status, Strong, ThreadState,
};
use log::{error, trace};

use crate::{
    terminal::{ChannelId, Terminal, BASIC_CHANNEL},
    utils::{ServiceSpecificException::IoError, TraceResult},
};

pub struct AidlChannel {
    reader: Arc<RwLock<Terminal>>,
    id: ChannelId,
}

impl AidlChannel {
    pub fn new_native_binder(
        reader: Arc<RwLock<Terminal>>,
        id: ChannelId,
        //death_recipient: DeathRecipient,
    ) -> Strong<dyn ISecureElementChannel> {
        BnSecureElementChannel::new_binder(
            AidlChannel { reader, id /*  _death_recipient: death_recipient */ },
            BinderFeatures::default(),
        )
    }

    fn internal_transmit(&self, apdu: &[u8]) -> std::result::Result<Vec<u8>, Status> {
        // This method exists primarily to ensure the read lock is released immediately after
        // transmission.
        self.reader.read().unwrap().transmit_on_channel(self.id, apdu)
    }
}

/// SAFETY:
/// [`AidlChannel`] contains nothing but an [`Arc<RwLock<T>>`] and an immutable primitive.
///
/// This is necessary because [`Terminal`] is not [`Send`], due to the contained [`SystemServices`].
unsafe impl Send for AidlChannel {}

/// SAFETY:
/// [`AidlChannel`] contains nothing but an [`Arc<RwLock<T>>`] and an immutable primitive.
///
/// This is necessary because [`Terminal`] is not [`Sync`], due to the contained [`SystemServices`].
unsafe impl Sync for AidlChannel {}

impl Drop for AidlChannel {
    fn drop(&mut self) {
        if !self.isClosed().unwrap_or(false) {
            let _ = self.close();
        }
    }
}

impl std::fmt::Debug for AidlChannel {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("AidlChannel").field("reader", &self.reader).field("id", &self.id).finish()
    }
}

impl binder::Interface for AidlChannel {}

#[allow(non_snake_case)]
impl ISecureElementChannel for AidlChannel {
    fn close(&self) -> Result<()> {
        trace!(
            "ISecureElementChannel::close called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );
        self.reader.write().unwrap().close_channel(self.id, /* send_select */ true);
        Ok(())
    }

    fn isClosed(&self) -> Result<bool> {
        trace!(
            "ISecureElementChannel::isClosed called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );
        Ok(self.reader.read().unwrap().is_channel_closed(self.id)).trace("isClosed")
    }

    fn isBasicChannel(&self) -> Result<bool> {
        trace!(
            "ISecureElementChannel::isBasicChannel called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );
        Ok(self.id == BASIC_CHANNEL).trace("isBasicChannel")
    }

    fn getSelectResponse(&self) -> Result<Option<Vec<u8>>> {
        trace!(
            "ISecureElementChannel::getSelectResponse called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );
        Ok(self.reader.read().unwrap().get_select_response(self.id)).trace("getSelectResponse")
    }

    /// SECURITY NOTE:  APDU and responst contents may contain sensitive data.  Any copies must be
    /// zeroized and the contents must not be logged, except with [`trace!`], which is disabled.
    fn transmit(&self, apdu: &[u8]) -> Result<Vec<u8>> {
        trace!(
            "ISecureElementChannel::transmit({}) called by {}:{}",
            hex::encode(apdu),
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );
        self.internal_transmit(apdu).map_err(|e| close_on_ioerror(&self.reader, e))
    }

    fn selectNext(&self) -> Result<bool> {
        todo!()
    }
}

pub fn close_on_ioerror(reader: &Arc<RwLock<Terminal>>, err: Status) -> Status {
    if err.exception_code() == SERVICE_SPECIFIC && err.service_specific_error() == IoError as i32 {
        error!("Got IOERROR from SE, closing all sessions.");
        reader.write().unwrap().close_sessions(/* send_select */ false);
    }
    err
}
