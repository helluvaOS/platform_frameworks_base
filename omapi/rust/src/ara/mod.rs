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

//! This crate implements a [Global Platform Secure Element Access
//! Control](https://globalplatform.org/wp-content/uploads/2024/08/GPD_SE_Access_Control_v1.1.0.10_PublicRvw.pdf)
//! Access Control Enforcer (ACE).
//!
//! The enforcer operates in the "Rules Cached" mode (not the deprecated "Instant Query" mode).
//! It parses the Response-ALL-REF-DO response data structure provided by the Access Rule
//! Application Master (ARA-M) applet, de-conflicts the rules, and provides an interface to query
//! for whether specific APDUs should be allowed or NFC events provided to a caller.
//!
//! This implementation is compliant with version 1.2.0, but there's no need to give it the result
//! of a GET DATA (Config) command (though that command should be sent, to inform the ARA-M that
//! the ACE is v1.2) because on the ACE side the behavioral changes needed to accommodate a
//! pre-1.2 ARA-M are not relevant to the "Rules Cached" mode.
//!
//! Unimplemented features include:
//!
//! *  Support for Access Rule Files (ARFs).
//! *  Support for instant query mode, which is deprecated and wouldn't work well for Android.
//!
//! The entry point to this library is [`build_rules`], which takes a buffer containing TLV
//! BER-encoded Response-ALL-REF-AR-DO returned by a compliant ARA-M for the GET DATA (All)
//! command.  [`build_rules`] parses the data and returns a [`Result<RuleCache>`].  The
//! [`RuleCache`] is the processed and cached ARA rule set, ready to be queried.
//!
//! To determine whether access should be permitted, call one of [`RuleCache::check_apdu`] or
//! [`RuleCache::check_nfc`], to compute APDU or NFC event access, respectively.  The functions
//! take two arguments, a [`DeviceAppId`] to identify the requesting host app and an [`AppletId`],
//! to identify the requested SE applet.
//!
//! Example:
//!
//! ```rust
//! use ara::{build_rules, RuleCache, DeviceAppId, AppletId};
//!
//! # fn main() -> anyhow::Result<()> {
//! // The TLV data must be read from the SE, and whenever something changes must be re-retrieved
//! // and re-parsed into a new RuleCache.  This example uses a snippet of static data with a
//! // single rule that matches any AID and App, and gives ALWAYS APDU access.  It does not include
//! // any NFC rules, so per Annex G, NFC access defaults to ALWAYS.
//! let tlv_data = hex::decode("ff400de20be1044f00c100e303d00101").unwrap();
//!
//! // Parse TLV and create RuleSet
//! let rules = build_rules(&tlv_data)?;
//!
//! // We need app certificates to create an app ID.  Make a Vec containing a (fake) cert hash.
//! let device_app_id = DeviceAppId::new(/* sha256 certs */ vec![[0;32]], /* sha1 certs */ vec![]);
//!
//! // Sample APDU
//! let apdu = [0x80, 0xA0, 0x00, 0x00, 0x00, 0x00];
//!
//! // The sample ruleset allows anything.
//! assert!(rules.check_apdu(&device_app_id, &AppletId::DefaultApplet, &apdu)?);
//! assert!(rules.check_nfc(&device_app_id, &AppletId::DefaultApplet));
//!
//! # Ok(())
//! # }
//! ```
//!
mod rules;
pub(crate) mod tlv;
pub use rules::{ApduAccessRule, AppletId, DeviceAppId, RuleCache};

use anyhow::{ensure, Result};

/// Parse TLV data and return a [`RuleCache`] object that can be used to determine
/// whether SE access should be permitted.
#[allow(dead_code)]
pub fn build_rules(data: &[u8]) -> Result<RuleCache> {
    let (tlv_obj, unused_buf) = tlv::parse(data)?;
    ensure!(unused_buf.is_empty(), "Input buffer contained extraneous data");
    RuleCache::from_tlv(tlv_obj)
}

#[test]
fn parse_test() -> anyhow::Result<()> {
    build_rules(&hex::decode("ff400de20be1044f00c100e303d00101").unwrap())?;
    Ok(())
}

#[test]
fn parse_with_leftover_data() -> anyhow::Result<()> {
    match build_rules(&hex::decode("ff400de20be1044f00c100e303d0010100").unwrap()) {
        Ok(_) => unreachable!(),
        Err(e) => assert_eq!(
            e.chain().last().unwrap().to_string(),
            "Input buffer contained extraneous data"
        ),
    }
    Ok(())
}
