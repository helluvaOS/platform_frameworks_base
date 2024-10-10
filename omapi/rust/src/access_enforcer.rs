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

//! TODO

/// [`CONFIGURABLE_LE`] is the Le value to use in GET_ALL, GET_NEXT and GET_REFRESH_TAG commands.
/// It's available to be customized by OEMs if their device or modem has problems with Le = 0x00.
pub(crate) const CONFIGURABLE_LE: u8 = 0x00;

use std::{cell::RefCell, sync::Arc};

use binder::{
    ExceptionCode::{ILLEGAL_ARGUMENT, ILLEGAL_STATE, SECURITY},
    Result,
};
use log::{debug, error, info, trace};

use crate::{
    ara::{
        tlv::{self, Tag},
        ApduAccessRule, AppletId, DeviceAppId, RuleCache,
    },
    system_services::{CallerId, PackageInfo, SeSecurityProfile, SystemServices},
    terminal::{ChannelId, Terminal},
    utils::{binder_exception, create_exception_status, TraceResult},
};

pub(crate) const ARA_M_AID: Option<&[u8]> =
    Some(&[0x0A0, 0x00, 0x00, 0x01, 0x51, 0x41, 0x43, 0x4C, 0x00]);
pub(crate) const GET_REFRESH_TAG: &[u8] = &[0x80, 0xCA, 0xDF, 0x20, CONFIGURABLE_LE];
pub(crate) const GET_ALL: &[u8] = &[0x80, 0xCA, 0xFF, 0x40, CONFIGURABLE_LE];
pub(crate) const GET_NEXT: &[u8] = &[0x80, 0xCA, 0xFF, 0x60, CONFIGURABLE_LE];

#[derive(Debug)]
pub enum CacheState {
    /// Indicates that the rules are loaded and available for use.
    Ready { rules: RuleCache, refresh_tag: Vec<u8> },
    /// Indicates that the rules are unavailable. The contained String explains why.
    Unavailable { reason: String },
}

impl CacheState {
    fn get_rules(&self) -> Result<&RuleCache> {
        match self {
            CacheState::Ready { rules, refresh_tag: _ } => Ok(rules),
            CacheState::Unavailable { reason } => {
                binder_exception(SECURITY, &format!("Rules unavailable because {reason}"))
            }
        }
    }
}

#[allow(dead_code)]
#[derive(Debug)]
pub struct AccessEnforcer {
    system_services: Arc<dyn SystemServices>,
    rule_cache: RefCell<CacheState>,
    security_profile: SeSecurityProfile,
}

#[allow(dead_code)]
impl AccessEnforcer {
    pub fn new(system_services: Arc<dyn SystemServices>) -> Self {
        let rule_cache = RefCell::new(CacheState::Unavailable {
            reason: "Access rules uninitialized".to_owned(),
        });
        let security_profile = system_services.get_security_profile();

        AccessEnforcer { system_services, rule_cache, security_profile }
    }

    /// Update the cached rules if necessary.  Returns Err if there was a problem communicating
    /// with the SE.
    ///
    /// Note that even if the rules haven't changed, this function is moderately expensive because
    /// it sends an APDU to the SE to get the refresh tag.
    pub fn update_rule_cache(&self, terminal: &Terminal, channel_id: ChannelId) -> Result<()> {
        let current_refresh_tag =
            read_refresh_tag(terminal, channel_id).trace("Refresh tag").unwrap_or_default();

        info!("Checking refresh tag {}", hex::encode(&current_refresh_tag));
        match &*self.rule_cache.borrow() {
            CacheState::Ready { rules: _, refresh_tag } => {
                if current_refresh_tag.is_empty() {
                    info!("Refresh tag could not be retrieved.")
                } else if current_refresh_tag == *refresh_tag {
                    info!("Refresh tag unchanged. Using cached access rules.");
                    return Ok(());
                } else {
                    info!("Refresh tag changed.");
                }
            }
            CacheState::Unavailable { reason: _ } => info!("No cached ARA rules."),
        }

        match read_rule_data(terminal, channel_id) {
            Ok(rules) => {
                *self.rule_cache.borrow_mut() =
                    CacheState::Ready { rules, refresh_tag: current_refresh_tag };
                Ok(())
            }
            Err(e) => {
                *self.rule_cache.borrow_mut() = CacheState::Unavailable { reason: e.to_string() };
                Err(e)
            }
        }
    }

    pub fn invalidate_rule_cache(&self, reason: String) {
        *self.rule_cache.borrow_mut() = CacheState::Unavailable { reason }
    }

    /// Clear the rule cache.
    pub fn reset(&mut self) {
        *self.rule_cache.borrow_mut() =
            CacheState::Unavailable { reason: "Access rules reset".to_string() };
    }

    /// Get APDU access policy for the specified AID, for the current caller.
    ///
    /// In the event that APDU access is completely denied, this will return [`Err`]`, rather than
    /// an [`ApduAccessRule`] object that indicates denial.  If it returns an [`ApduAccessRule`]
    /// object, the caller can use [`ApduAccessRule::allow_apdu`] to test whether a given APDU is
    /// allowed.
    pub fn get_policy(&self, aid: &[u8], _p2: i8) -> Result<ApduAccessRule> {
        if self.security_profile.full_access {
            return Ok(ApduAccessRule::Always);
        }

        if !self.security_profile.use_ara {
            return Ok(ApduAccessRule::Never);
        }

        let app_id = match self.system_services.get_caller_package_info() {
            Ok(CallerId::ApplicationPackage(pkg_infos)) => package_info_to_app_id(pkg_infos),
            Ok(CallerId::SystemComponent(_)) => todo!(),
            Err(e) => {
                info!("Couldn't retrieve caller info (normal during boot).  Checking without it. ({e})");
                DeviceAppId::new(Vec::new(), Vec::new(), Vec::new())
            }
        };

        let cache = self.rule_cache.borrow();
        match cache.get_rules()?.get_apdu_rule(&app_id, &AppletId::new(aid)) {
            ApduAccessRule::Never => binder_exception(SECURITY, "Denied by access rules."),
            rule => Ok(rule.clone()),
        }
    }

    pub fn get_aid(&self) -> Option<&'static [u8]> {
        ARA_M_AID
    }

    pub fn get_security_profile(&self) -> &SeSecurityProfile {
        &self.security_profile
    }
}

fn package_info_to_app_id(pkg_infos: Vec<PackageInfo>) -> DeviceAppId {
    let pkg_names = pkg_infos.iter().map(|info| info.package_name.clone()).collect();
    let sha1s = pkg_infos.iter().flat_map(|info| info.sha1s.iter().cloned()).collect();
    let sha256s = pkg_infos.iter().flat_map(|info| info.sha256s.iter().cloned()).collect();
    DeviceAppId::new(sha256s, sha1s, pkg_names)
}

fn read_refresh_tag(terminal: &Terminal, channel_id: ChannelId) -> Result<Vec<u8>> {
    debug!("Reading ARA refresh tag.");
    let response = terminal.transmit_on_channel(channel_id, GET_REFRESH_TAG)?;
    check_status_words(&response, "GET REFRESH")?;
    Ok(RefreshTagDo::from_ber(&response[..response.len() - 2])?.to_vec())
}

fn check_status_words(response: &[u8], context: &str) -> Result<()> {
    if response.len() < 2 {
        return binder_exception(ILLEGAL_STATE, &format!("Response to {context} too short."));
    }

    if response[response.len() - 2..] != [0x90, 0x00] {
        return binder_exception(
            ILLEGAL_STATE,
            &format!(
                "{context} failed with status {}",
                hex::encode(&response[response.len() - 2..])
            ),
        );
    }

    Ok(())
}

fn read_rule_data(terminal: &Terminal, channel_id: ChannelId) -> Result<RuleCache> {
    info!("Reading ARA rules.");
    let response = terminal.transmit_on_channel(channel_id, GET_ALL)?;

    check_status_words(&response, "GET ALL")?;

    let (_tag, len, unparsed) = tlv::parse_header(&response[..response.len() - 2], &mut 0)
        .map_err(|_| {
            create_exception_status(ILLEGAL_STATE, "Failed to parse ALL-REF-AR-DO header")
        })?;

    let mut bytes_needed = if len > unparsed.len() { unparsed.len() - len } else { 0 };
    let mut rule_data = response;
    while bytes_needed > 0 {
        let mut response = terminal.transmit_on_channel(channel_id, GET_NEXT)?;
        check_status_words(&response, "GET NEXT")?;
        response.resize(response.len() - 2, 0);
        if response.len() > bytes_needed {
            error!("GET NEXT returned too much data");
            response.resize(bytes_needed, 0);
        }
        bytes_needed -= response.len();
        rule_data.extend(response);
    }

    trace!("Got ARA rule data: {}", hex::encode(&rule_data));
    let (tlv, _unused_data) = tlv::parse(&rule_data)
        .map_err(|e| create_exception_status(ILLEGAL_ARGUMENT, &format!("{e:?}")))?;
    trace!("Parsed ARA rules: {tlv:#?}");
    RuleCache::from_tlv(tlv)
        .map_err(|e| create_exception_status(ILLEGAL_ARGUMENT, &format!("{e:?}")))
}

#[derive(Debug)]
struct RefreshTagDo([u8; 8]);

impl RefreshTagDo {
    fn from_ber(data: &[u8]) -> Result<Self> {
        let (obj, _) = tlv::parse(data).map_err(|_| {
            create_exception_status(
                ILLEGAL_STATE,
                &format!("Failed to parse RefreshTagDo {}", hex::encode(data)),
            )
        })?;
        Self::from_tlv(&obj)
    }

    fn from_tlv(tlv_obj: &tlv::Object) -> Result<Self> {
        trace!("RefreshTagDo: {tlv_obj:?}");
        if *tlv_obj.tag() != Tag::ResponseRefreshTagDo {
            return binder_exception(ILLEGAL_STATE, &format!("Got {tlv_obj:?} from GET REFRESH"));
        }

        match tlv_obj.content() {
            tlv::Value::Primitive(data) => (*data)
                .try_into()
                .map(Self)
                .map_err(|_| create_exception_status(ILLEGAL_STATE, "Invalid")),
            _ => binder_exception(
                ILLEGAL_STATE,
                &format!("Invalid content {} in RespnseRefreshTagDo", tlv_obj.content()),
            ),
        }
    }

    fn to_vec(&self) -> Vec<u8> {
        self.0.to_vec()
    }
}

#[cfg(test)]
mod tests {}
