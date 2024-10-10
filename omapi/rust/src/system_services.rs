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

//! This module defines a trait that provides information from the system.

use android_hardware_secure_element::aidl::android::hardware::secure_element::ISecureElement::ISecureElement;
use binder::{Result, Strong};
use bssl_crypto::digest::{InsecureSha1, Sha256};

#[derive(Debug)]
/// [`SeSecurityProfile`] defines overall policy for access control to SE applets.  In general,
/// policy is default-deny.  That is, if there isn't some policy that allows an app to access an
/// applet, it may not.
pub struct SeSecurityProfile {
    /// If true, rules are read from the ARA applet and may provide access.
    pub use_ara: bool,
    /// If true, all access is allowed.
    pub full_access: bool,
}

/// Android package information bundle, used to describe a caller.
pub struct PackageInfo {
    /// Package name.
    pub package_name: String,
    /// SHA1 hashes of APK signing certificates.
    pub sha1s: Vec<[u8; 20]>,
    /// SHA256 hashes of APK signing certificates.
    pub sha256s: Vec<[u8; 32]>,
}

/// Enumeration that describes the way OMAPI callers may be identified for access control.
pub enum CallerId {
    /// Caller identity expressed as a set of Android package information bundles.
    ApplicationPackage(Vec<PackageInfo>),
    /// Caller idientiy expressed as a UUID.
    SystemComponent(/* uuid */ [u8; 20]),
}

/// Trait that provides mockable access to system services needed by libse_service.
#[mockall::automock]
pub trait SystemServices: std::fmt::Debug {
    /// Returns the UUID(s) and certificate hash(es) of the calling device application.
    fn get_caller_package_info(&self) -> Result<CallerId>;

    /// Returns an SE HAL binder object for the specified SE name.  If `wait` is true, will wait
    /// until the SE HAL is available (potentially waiting forever).
    fn get_se_hal(&self, name: &str, wait: bool) -> Result<Strong<dyn ISecureElement>>;

    /// Returns the platform security configuration.
    fn get_security_profile(&self) -> SeSecurityProfile;
}

impl PackageInfo {
    /// Create package info by hashing a set of certificates.
    pub fn new<I>(package_name: String, cert_iter: I) -> Self
    where
        I: Iterator<Item = Vec<u8>>,
    {
        let (sha1s, sha256s) =
            cert_iter.map(|cert| ({ InsecureSha1::hash(&cert) }, { Sha256::hash(&cert) })).unzip();
        PackageInfo { package_name, sha1s, sha256s }
    }
}
