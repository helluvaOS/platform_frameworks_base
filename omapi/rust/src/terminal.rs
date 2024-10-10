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

use std::{
    collections::HashMap,
    fmt::Display,
    mem::swap,
    sync::{Arc, RwLock, Weak},
};

use android_hardware_secure_element::aidl::android::hardware::secure_element::ISecureElement as HwSe;
use android_hardware_secure_element::aidl::android::hardware::secure_element::{
    ISecureElement::ISecureElement,
    ISecureElementCallback::{BnSecureElementCallback, ISecureElementCallback},
};
use binder::{
    BinderFeatures,
    ExceptionCode::{
        ILLEGAL_ARGUMENT, ILLEGAL_STATE, SECURITY, SERVICE_SPECIFIC, UNSUPPORTED_OPERATION,
    },
    Result, Status, Strong,
};
use log::{debug, error, info, trace};
use zeroize::{Zeroize, ZeroizeOnDrop};

use crate::{
    access_enforcer::AccessEnforcer,
    ara::ApduAccessRule,
    system_services::SystemServices,
    utils::{
        binder_exception, create_exception_status, service_specific_exception,
        ServiceSpecificException::*, TraceResult,
    },
};

#[derive(Debug, PartialEq, Eq, Hash, Clone, Copy, PartialOrd, Ord)]
pub struct SessionId(pub usize);

#[derive(Debug, PartialEq, Eq, Hash, Clone, Copy, PartialOrd, Ord)]
pub struct ChannelId(pub i8);
pub const BASIC_CHANNEL: ChannelId = ChannelId(0);

#[derive(Debug, Clone, PartialEq)]
pub struct SelectResponse(pub Vec<u8>);

pub type SessionMap = HashMap<SessionId, Vec<ChannelId>>;
pub type ChannelMap = HashMap<ChannelId, (SelectResponse, Option<SessionId>, ApduAccessRule)>;

#[derive(Debug)]
pub struct Terminal {
    /// Name of this reader.  It's critical that these names be globally-unique.  In Android, this
    /// is not a problem as long as only one SeReader is created for each SE HAL service.  For unit
    /// tests (which run in parallel) we have to make the names unique for each test thread.
    name: String,

    /// Handle of the underlying SE HAL instance, which is the binder service that communicates
    /// with the actual hardware.
    se_hal: Strong<dyn ISecureElement>,

    /// AcesssEnforcer for the applets on this terminal.
    access_enforcer: AccessEnforcer,

    /// True if the SE HAL is connected to the SE.  May be false if the SE is a SIM which has been
    /// removed from the device.
    is_connected: bool,

    /// True if the basic channel was opened without specifying an AID.  Not meaningful if the
    /// basic channel is not yet open.
    is_default_app_selected_on_basic_channel: bool,

    /// Open sessions.
    sessions: SessionMap,

    /// Open channels.
    channels: ChannelMap,

    /// Counter used to create session IDs.
    session_id_counter: usize,
}

impl Terminal {
    pub fn new(
        name: &str,
        wait: bool,
        system_services: Arc<dyn SystemServices>,
    ) -> Result<Terminal> {
        let se_hal = system_services.get_se_hal(name, wait)?;
        let access_enforcer = AccessEnforcer::new(system_services);

        Ok(Terminal {
            name: name.to_owned(),
            se_hal,
            access_enforcer,
            is_connected: false,
            is_default_app_selected_on_basic_channel: true,
            sessions: SessionMap::new(),
            channels: ChannelMap::new(),
            session_id_counter: 0,
        })
    }

    pub fn initialize(self_arc: &Arc<RwLock<Terminal>>) -> Result<()> {
        // The acquisition of the se_hal ref is wrapped in a function to ensure that the lock is
        // dropped before we call init, in case the the SE HAL init method invokes the callback
        // before returning, because the callback will need to acquire the same lock.
        let se_hal = clone_se_hal_ref(self_arc);
        se_hal.init(&SeHalCallback::new_native_binder(Arc::downgrade(self_arc)))
    }

    pub fn is_secure_element_present(&self) -> Result<bool> {
        self.se_hal.isCardPresent()
    }

    pub fn open_session(&mut self) -> Result<SessionId> {
        if !self.is_secure_element_present()? {
            service_specific_exception(SecureElementNotPresent, "Secure Element is not present.")?
        }

        let session_id = SessionId(self.session_id_counter);
        self.sessions.insert(session_id, Vec::new());
        self.session_id_counter += 1;

        trace!("Opened {session_id}");
        Ok(session_id)
    }

    pub fn close_sessions(&mut self, send_select: bool) {
        self.close_channels(send_select);
        self.sessions.drain().for_each(|(id, _)| trace!("Closed {id}"));
        assert!(self.sessions.is_empty());
    }

    pub fn reset(&self) -> Result<bool> {
        // TODO check SECURE_ELEMENT_PRIVILEGED_OPERATION permission.
        if let Err(e) = self.se_hal.reset() {
            error!("Got error {e} resetting SE {}.", self.name);
            // It's odd that we don't propagate the error, but the Java implementation doesn't.
            Ok(false)
        } else {
            Ok(true)
        }
    }

    pub fn get_atr(&self) -> Result<Option<Vec<u8>>> {
        if !self.is_connected {
            return Ok(None);
        }

        let atr = self.se_hal.getAtr()?;
        debug!("ATR: [{}]", hex::encode(&atr));

        Ok((!atr.is_empty()).then_some(atr))
    }

    pub fn close_session(&mut self, id: SessionId, send_select: bool) {
        trace!("Closing {id}");
        if let Some(mut channel_ids) = self.sessions.remove(&id) {
            for id in channel_ids.drain(..) {
                self.close_channel_internal(id, send_select);
            }
        } else {
            debug!("Attempted to close closed {id}");
        }
    }

    pub fn close_session_channels(&mut self, id: SessionId, send_select: bool) {
        let mut tmp = Vec::new();
        if let Some(channel_ids) = self.sessions.get_mut(&id) {
            swap(channel_ids, &mut tmp);
        } else {
            error!("Attempted to close channels for closed {id}");
            return;
        };

        for id in itertools::sorted(tmp.iter()).rev() {
            self.channels.remove(id);
            self.close_channel_internal(*id, send_select);
        }
    }

    pub fn is_session_closed(&self, session_id: SessionId) -> bool {
        !self.sessions.contains_key(&session_id)
    }

    pub fn open_basic_channel(
        &mut self,
        session_id: SessionId,
        aid: Option<&[u8]>,
        p2: i8,
    ) -> Result<Option<ChannelId>> {
        trace!(
            "{session_id}: open_basic_channel() {} P2 = 0x{p2:02x}",
            aid.map_or("None".to_string(), hex::encode)
        );

        if !self.is_channel_closed(BASIC_CHANNEL) {
            info!("{session_id}: Attempted to re-open basic channel");
            return Ok(None);
        }

        let aid = aid.unwrap_or_default();
        self.check_channel_open_requirements(Some(session_id), p2, aid)?;

        let access_policy = self.access_enforcer.get_policy(aid, p2)?;

        if !self.is_channel_closed(BASIC_CHANNEL) {
            error!("{session_id}: Basic channel in use");
            return Ok(None);
        }

        if aid.is_empty() && !self.is_default_app_selected_on_basic_channel {
            error!("{session_id} : Default application is not selected");
            return Ok(None);
        }

        let select_response = match self.se_hal.openBasicChannel(aid, p2) {
            Ok(response) => response,
            Err(status) => return convert_hw_exception(status),
        };

        if !aid.is_empty() {
            self.is_default_app_selected_on_basic_channel = false
        };

        self.create_channel(
            Some(session_id),
            BASIC_CHANNEL,
            SelectResponse(select_response),
            access_policy,
        )
    }

    pub fn open_logical_channel(
        &mut self,
        session_id: Option<SessionId>,
        aid: Option<&[u8]>,
        p2: i8,
    ) -> Result<Option<ChannelId>> {
        trace!(
            "{}: open_logical_channel() {} P2 = 0x{p2:02x}",
            session_id.as_ref().map_or("No session".to_string(), SessionId::to_string),
            aid.map_or("None".to_string(), hex::encode)
        );

        let aid = aid.unwrap_or_default();
        self.check_channel_open_requirements(session_id, p2, aid)?;

        let access_policy = if session_id.is_none() {
            // This is an internally-opened channel, e.g. for ARA-M access.
            ApduAccessRule::Always
        } else {
            self.access_enforcer.get_policy(aid, p2)?
        };

        let response = match self.se_hal.openLogicalChannel(aid, p2) {
            Ok(response) => response,
            Err(status) => return convert_hw_exception(status),
        };

        if response.channelNumber <= 0 {
            error!("Invalid logical channel {} received from SE", response.channelNumber);
            return Ok(None);
        }

        self.create_channel(
            session_id,
            ChannelId(response.channelNumber),
            SelectResponse(response.selectResponse),
            access_policy,
        )
    }

    pub fn close_channel(&mut self, channel_id: ChannelId, send_select: bool) {
        if let Some((_, session_id, _)) = self.channels.remove(&channel_id) {
            self.close_channel_internal(channel_id, send_select);

            if let Some(session_id) = session_id {
                let channel_ids = self.sessions.get_mut(&session_id);
                if let Some(channel_ids) = channel_ids {
                    channel_ids.retain(|&id| id != channel_id);
                } else {
                    error!("Closed {channel_id} referenced non-existentend {session_id}");
                }
            }
        } else {
            error!("Got request to close already-closed {channel_id}")
        }
    }

    pub fn is_channel_closed(&self, id: ChannelId) -> bool {
        !self.channels.contains_key(&id)
    }

    pub fn get_select_response(&self, id: ChannelId) -> Option<Vec<u8>> {
        self.channels.get(&id).map(|v| v.0 .0.clone())
    }

    /// SECURITY NOTE: APDU and response contents may be sensistive, so any copies must be
    /// zeroized and the content must not be logged, except with [`trace!`], which is disabled.
    ///
    /// This method needs to copy the APDU to modify the CLA byte, so it puts the copy into an
    /// [`Apdu`] instance, which zeroizes on drop.  This method does not copy the response data,
    /// just passes it up.
    pub fn transmit_on_channel(&self, id: ChannelId, apdu: &[u8]) -> Result<Vec<u8>> {
        if self.is_channel_closed(id) {
            return binder_exception(ILLEGAL_STATE, &format!("Channel {id} is closed"));
        }

        let mut apdu = Apdu::new(apdu)?;
        apdu.check_disallowed_iso_commands(/* privileged_caller */ true)?;
        apdu.set_channel(id)?;

        let access_policy = &self.channels.get(&id).expect("Unopened channels cannot be used").2;
        if access_policy.allow_apdu(apdu.header()) {
            self.transmit_and_get_response(apdu)
        } else {
            binder_exception(SECURITY, "Policy disallows provided APDU")
        }
    }

    pub fn on_state_change(&mut self, connected: bool, debug_reason: &str) -> Result<()> {
        info!("on_state_change: connected: {connected} reason: {debug_reason}");
        self.is_connected = connected;

        if connected {
            if let Err(e) = self.initialize_access_enforcer() {
                error!("Failed to initialize AccessEnforder: {e}");
            }
            self.is_default_app_selected_on_basic_channel = true;
        } else {
            info!("Reader {} disconnected, resetting ACE", self.name);
            self.access_enforcer.reset();
        }

        // TODO send state changed message.

        Ok(())
    }

    fn initialize_access_enforcer(&mut self) -> Result<()> {
        info!("Initializing access enforcer.");
        self.close_channels(/* send_select */ false);
        let aid = self.access_enforcer.get_aid();

        debug!("Opening logical channel for ARA-M applet.");
        match self.open_logical_channel(None, aid, 0x00) {
            Ok(Some(channel_id)) => {
                trace!("Opened {channel_id}");
                let result = if self.access_enforcer.get_security_profile().use_ara {
                    self.access_enforcer.update_rule_cache(self, channel_id)
                } else {
                    Ok(())
                };
                self.close_channel(channel_id, false);
                result
            }
            Ok(None) => {
                self.access_enforcer
                    .invalidate_rule_cache("SE returned invalid channel ID.".to_owned());
                Ok(())
            }
            Err(e) => {
                error!("Unable to open SE channel to get ARA rules: {e}");
                self.access_enforcer.invalidate_rule_cache(e.to_string());
                Err(e)
            }
        }
    }

    /// SECURITY NOTE:  APDU and response contents may be sensitive, so any copies must be
    /// zeroized and the content must not be logged, except with [`trace!`], which is disabled.
    fn transmit_and_get_response(&self, mut apdu: Apdu) -> Result<Vec<u8>> {
        if !self.is_connected {
            return service_specific_exception(IoError, "Secure Element is not connected");
        }

        let (mut response, sw1, sw2) = self.send_apdu(&apdu)?;

        if sw1 == 0x6C {
            trace!("Wrong Le field, re-sending with correct value {sw2:#04x}");
            apdu.set_last(sw2);
            self.transmit_and_get_response(apdu).trace("transmit (corrected Le)")
        } else if sw1 == 0x61 {
            loop {
                let (mut get_data_rsp, sw1, sw2) =
                    self.send_apdu(&Apdu::get_data_command(apdu.cla(), sw2))?;
                response.extend_from_slice(&get_data_rsp);
                get_data_rsp.zeroize();

                if sw1 != 0x61 {
                    response.extend([sw1, sw2].iter());
                    return Ok(response);
                }
            }
        } else {
            response.extend([sw1, sw2].iter());
            Ok(response)
        }
    }

    /// SECURITY NOTE:  APDU and response contents may be sensitive, so any copies must be
    /// zeroized and the content must not be logged, except with [`trace!`], which is disabled.
    fn send_apdu(&self, apdu: &Apdu) -> Result<(Vec<u8>, /* sw1 */ u8, /* sw2 */ u8)> {
        trace!("Transmitting: {apdu}");
        let mut response = self.se_hal.transmit(&apdu.0).trace("transmit")?;
        if response.len() < 2 {
            return too_short_response_exception(&response);
        }
        let sw2 = response.pop().unwrap();
        let sw1 = response.pop().unwrap();
        Ok((response, sw1, sw2))
    }

    fn close_channels(&mut self, send_select: bool) {
        let to_close: Vec<_> = self.channels.drain().map(|(k, _)| k).collect();
        for channel_id in itertools::sorted(to_close).rev() {
            self.close_channel_internal(channel_id, send_select);
        }
        self.sessions.values_mut().for_each(|channel_ids| channel_ids.clear());
    }

    fn close_channel_internal(&mut self, id: ChannelId, send_select: bool) {
        trace!("Closing {id}.");

        if id == BASIC_CHANNEL && send_select {
            info!("Closing basic channel.  Sending SELECT without AID.");
            let _ = self.select(None);
        }

        if !self.is_connected {
            debug!("Can't actually close {id}, reader isn't connected.");
        } else if let Err(e) = self.se_hal.closeChannel(id.0) {
            // Don't report errors closing the basic channel; they're expected.
            if id != BASIC_CHANNEL {
                error!("Error closing channel {}: {e}.", id.0);
            }
        }

        trace!("Closed {id}");
    }

    // select takes &mut self because transmit may close the sessions.
    fn select(&mut self, aid: Option<Vec<u8>>) -> Result<()> {
        let response = self.transmit_and_get_response(Apdu::select_command(aid))?;
        if response == vec![0x90, 0x00] {
            Ok(())
        } else {
            service_specific_exception(
                NoSuchElement,
                &format!("Incorrect status word {:#?}", response),
            )
        }
    }

    fn create_channel(
        &mut self,
        session_id: Option<SessionId>,
        channel_id: ChannelId,
        select_response: SelectResponse,
        access_policy: ApduAccessRule,
    ) -> Result<Option<ChannelId>> {
        if let Some(session_id) = session_id {
            trace!("{session_id}: Opened {channel_id}, {select_response}");
        } else {
            trace!("(No session): Opened {channel_id}, {select_response}");
        }

        if self.channels.insert(channel_id, (select_response, session_id, access_policy)).is_some()
        {
            error!("{session_id:?}: Re-opened un-closed {channel_id}.");
        }

        if let Some(session_id) = session_id {
            self.sessions
                .get_mut(&session_id)
                .ok_or(create_exception_status(
                    ILLEGAL_STATE,
                    &format!("Attempt to create channel in closed {session_id}"),
                ))?
                .push(channel_id);
        }

        Ok(Some(channel_id))
    }

    fn check_channel_open_requirements(
        &mut self,
        session_id: Option<SessionId>,
        p2: i8,
        aid: &[u8],
    ) -> Result<()> {
        self.check_connected()?;
        if let Some(session_id) = session_id {
            self.check_session_open(session_id)?
        };
        validate_p2(p2)?;
        validate_aid(aid)?;
        Ok(())
    }

    fn check_connected(&mut self) -> Result<()> {
        if !self.is_connected {
            service_specific_exception(
                SecureElementNotConnected,
                "Secure Element is not connected",
            )?;
        };
        Ok(())
    }

    fn check_session_open(&mut self, session_id: SessionId) -> Result<()> {
        if self.is_session_closed(session_id) {
            return binder_exception(ILLEGAL_STATE, "Session is closed");
        }
        Ok(())
    }

    #[cfg(test)]
    pub fn get_open_sessions(&self) -> SessionMap {
        self.sessions.clone()
    }
}

const CMD_APDU_LENGTH_CASE1: usize = 4;
const CMD_APDU_LENGTH_CASE2: usize = 5;
const CMD_APDU_LENGTH_CASE2_EXTENDED: usize = 7;
const CMD_APDU_LENGTH_CASE3_WITHOUT_DATA: usize = 5;
const CMD_APDU_LENGTH_CASE3_WITHOUT_DATA_EXTENDED: usize = 7;
const CMD_APDU_LENGTH_CASE4_WITHOUT_DATA: usize = 6;
const CMD_APDU_LENGTH_CASE4_WITHOUT_DATA_EXENDED: usize = 9;

const MAX_EXPECTED_DATA_LENGTH: usize = 1 + u16::MAX as usize;

const OFFSET_CLA: usize = 0;
const OFFSET_INS: usize = 1;
const OFFSET_P1: usize = 2;
const _OFFSET_P2: usize = 3;
const OFFSET_P3: usize = 4;
const OFFSET_DATA: usize = 5;
const OFFSET_DATA_EXTENDED: usize = 7;

#[derive(ZeroizeOnDrop)]
struct Apdu(Vec<u8>);

impl Apdu {
    fn new(apdu: &[u8]) -> Result<Self> {
        if apdu.len() < CMD_APDU_LENGTH_CASE1 {
            return binder_exception(
                ILLEGAL_ARGUMENT,
                &format!("Invalid length for command ({})", apdu.len()),
            );
        }

        if apdu[OFFSET_CLA] == 0xFF {
            return binder_exception(
                ILLEGAL_ARGUMENT,
                &format!("Invalid CLA ({:#04x})", apdu[OFFSET_CLA]),
            );
        }

        let ins = apdu[OFFSET_INS];
        if (ins & 0xF0) == 0x60 || (ins & 0xF0) == 0x90 {
            return binder_exception(
                ILLEGAL_ARGUMENT,
                &format!("Invalid value of INS ({:#04x}. 0x6X and 0x9X are not valid values", ins),
            );
        };

        if apdu.len() == CMD_APDU_LENGTH_CASE1 {
            // Case 1
        } else if apdu.len() == CMD_APDU_LENGTH_CASE2 {
            // Case 2S
            Self::validate_le(apdu[OFFSET_P3].into())?
        } else if apdu[OFFSET_P3] != 0 {
            let lc: usize = apdu[OFFSET_P3].into();
            if apdu.len() == CMD_APDU_LENGTH_CASE3_WITHOUT_DATA + lc {
                // Case 3S
            } else if apdu.len() == CMD_APDU_LENGTH_CASE4_WITHOUT_DATA + lc {
                // Case 4S
                Self::validate_le(apdu[apdu.len() - 1].into())?;
            } else {
                return binder_exception(
                    ILLEGAL_ARGUMENT,
                    &format!("Unexpected value of Lc({lc})"),
                );
            }
        } else if apdu.len() == CMD_APDU_LENGTH_CASE2_EXTENDED {
            // Case 2E
            Self::validate_le(
                ((apdu[OFFSET_DATA] as usize) << 8) + apdu[OFFSET_DATA + 1] as usize,
            )?;
        } else if apdu.len() <= OFFSET_DATA_EXTENDED {
            return binder_exception(
                ILLEGAL_ARGUMENT,
                &format!("Unexpected value of Lc or Le {}", apdu.len()),
            );
        } else {
            let lc: usize = ((apdu[OFFSET_DATA] as usize) << 8) + apdu[OFFSET_DATA + 1] as usize;
            if lc == 0 {
                return binder_exception(ILLEGAL_ARGUMENT, "Lc can't be 0");
            } else if apdu.len() == CMD_APDU_LENGTH_CASE3_WITHOUT_DATA_EXTENDED + lc {
                // Case 3E
            } else if apdu.len() == CMD_APDU_LENGTH_CASE4_WITHOUT_DATA_EXENDED + lc {
                // Case 4E
                Self::validate_le(
                    ((apdu[apdu.len() - 2] as usize) << 8) + apdu[apdu.len() - 1] as usize,
                )?;
            } else {
                return binder_exception(
                    ILLEGAL_ARGUMENT,
                    &format!("Unexpected value of Lc ({lc})"),
                );
            }
        };

        Ok(Self(apdu.to_vec()))
    }

    fn header(&self) -> &[u8; 4] {
        self.0[0..4]
            .try_into()
            .expect("It's impossible to create an Apdu with less than four bytes")
    }

    fn get_data_command(cla: u8, sw2: u8) -> Self {
        Self(vec![cla, 0xC0, 0x00, 0x00, sw2])
    }

    fn select_command(aid: Option<Vec<u8>>) -> Self {
        let aid = aid.unwrap_or_default();
        let mut select_command = vec![0x00, 0xA4, 0x04, 0x00, aid.len() as u8];
        select_command.extend(aid);
        Self(select_command)
    }

    fn set_last(&mut self, value: u8) {
        self.0.pop();
        self.0.push(value);
    }

    /// Updates the CLA byte to specify the channel ID, with correct interindustry class byte
    /// coding.  See Global Platform Card Specification 2.3.1, 11.1.4.
    fn set_channel(&mut self, id: ChannelId) -> Result<()> {
        if self.0.is_empty() {
            return binder_exception(ILLEGAL_ARGUMENT, "Command must not be empty");
        }

        self.0[OFFSET_CLA] = match id.0 {
            0..4 => {
                // Clear bit 7 to indicate first interindustry class byte coding, and encode channel
                // into bits 0 and 1.
                (self.cla() & 0xBC) | id.0 as u8
            }
            4..20 => {
                let secure_messaging_bit =
                    if ((self.cla() & 0x40) == 0x00) && ((self.cla() & 0x0C) != 0) {
                        0x20
                    } else {
                        0x00
                    };

                // Set bit 7 to indicate further interindustry class byte coding, and encode channel -
                // 4 into bits 0 through 3.  Also set bit 6 if using secure messaging.
                (self.cla() & 0xB0) | 0x40 | secure_messaging_bit | (id.0 as u8 - 4)
            }
            _ => return binder_exception(ILLEGAL_ARGUMENT, &format!("Invalid {id}")),
        };

        Ok(())
    }

    fn cla(&self) -> u8 {
        self.0[OFFSET_CLA]
    }

    fn ins(&self) -> u8 {
        self.0[OFFSET_INS]
    }

    fn p1(&self) -> u8 {
        self.0[OFFSET_P1]
    }

    fn validate_le(le: usize) -> Result<()> {
        if le > MAX_EXPECTED_DATA_LENGTH {
            binder_exception(ILLEGAL_ARGUMENT, &format!("Invalid value for Le parameter ({le})"))
        } else {
            Ok(())
        }
    }

    fn check_disallowed_iso_commands(&self, privileged_caller: bool) -> Result<()> {
        let is_iso_command = self.cla() & 0x80 == 0 && self.cla() & 0x60 != 0x20;
        if is_iso_command {
            match self.ins() {
                0x70 => binder_exception(SECURITY, "MANAGE CHANNEL command not allowed."),
                0xA4 => {
                    if self.p1() == 0x04 && !privileged_caller {
                        binder_exception(SECURITY, "SELECT by DF name command not allowed.")
                    } else {
                        Ok(())
                    }
                }
                _ => Ok(()),
            }
        } else {
            Ok(())
        }
    }
}

impl Display for Apdu {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}", hex::encode(&self.0))
    }
}

fn too_short_response_exception<T>(response: &Vec<u8>) -> Result<T> {
    service_specific_exception(
        IoError,
        &format!("Error in transmit(), too-short response {}", hex::encode(response)),
    )
}

fn clone_se_hal_ref(self_arc: &Arc<RwLock<Terminal>>) -> Strong<dyn ISecureElement> {
    self_arc.read().unwrap().se_hal.clone()
}

fn convert_hw_exception(status: Status) -> Result<Option<ChannelId>> {
    debug!("Got error {status:?} from SE");
    if status.exception_code() == SERVICE_SPECIFIC {
        match status.service_specific_error() {
            HwSe::CHANNEL_NOT_AVAILABLE => {
                // I would think that returning an error would be the right thing to do, but the
                // Java implementation just returns null, so we do that.
                Ok(None)
            }
            HwSe::UNSUPPORTED_OPERATION => binder_exception(
                UNSUPPORTED_OPERATION,
                "Unsupported operation when opening channel",
            ),
            HwSe::IOERROR => service_specific_exception(IoError, "I/O error when opening channel"),
            HwSe::NO_SUCH_ELEMENT_ERROR => {
                service_specific_exception(NoSuchElement, "No such element when opening channel")
            }
            other => {
                error!("Unknown service-specific error {other} when opening channel");
                Err(status)
            }
        }
    } else {
        error!("Unexpected binder error {:?}", status.exception_code());
        Err(status)
    }
}

fn validate_aid(aid: &[u8]) -> Result<()> {
    match aid.len() {
        0 | 5..=16 => Ok(()),
        _ => binder_exception(ILLEGAL_ARGUMENT, "AID out of range"),
    }
}

fn validate_p2(p2: i8) -> Result<()> {
    match p2 {
        0x00 | 0x04 | 0x08 | 0x0C => Ok(()),
        other => {
            binder_exception(UNSUPPORTED_OPERATION, &format!("p2 not supported: 0x{other:02x}"))
        }
    }
}

#[derive(Debug)]
struct SeHalCallback {
    reader: Weak<RwLock<Terminal>>,
}

impl SeHalCallback {
    fn new_native_binder(reader: Weak<RwLock<Terminal>>) -> Strong<dyn ISecureElementCallback> {
        BnSecureElementCallback::new_binder(SeHalCallback { reader }, BinderFeatures::default())
    }
}

/// SAFETY:
/// [`SeHalCallback`] contains nothing but an [`Arc<RwLock<T>>`] and an immutable primitive.
///
/// This is necessary because [`Terminal`] is not [`Send`], due to the contained [`SystemServices`].
unsafe impl Send for SeHalCallback {}

/// SAFETY:
/// [`SeHalCallback`] contains nothing but an [`Arc<RwLock<T>>`] and an immutable primitive.
///
/// This is necessary because [`Terminal`] is not [`Sync`], due to the contained [`SystemServices`].
unsafe impl Sync for SeHalCallback {}

impl binder::Interface for SeHalCallback {}

#[allow(non_snake_case)]
impl ISecureElementCallback for SeHalCallback {
    fn onStateChange(&self, connected: bool, debug_reason: &str) -> Result<()> {
        self.reader.upgrade().map_or_else(
            || {
                error!("Failed to upgrade weak ref, not handling onStateChange");
                Ok(())
            },
            |r| r.write().unwrap().on_state_change(connected, debug_reason),
        )
    }
}

impl Display for SessionId {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "SessionId({})", self.0)
    }
}

impl Display for ChannelId {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "ChannelId({})", self.0)
    }
}

impl Display for SelectResponse {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "SelectResponse({})", hex::encode(&self.0))
    }
}
