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

//! This crate implements ISecureElementService, which provides GP OMAPI.

use log::{debug, error, info, trace};
use std::{
    panic,
    sync::{Arc, Mutex},
};

use android_hardware_secure_element::aidl::android::hardware::secure_element::ISecureElement::ISecureElement;
use anyhow::Result;
use binder::{binder_impl::IBinderInternal, ExceptionCode::ILLEGAL_ARGUMENT, Strong};
use packagemanager_aidl::aidl::android::content::pm::{
    IPackageManagerNative::IPackageManagerNative, PackageInfoNative::PackageInfoNative,
};

use se_service::{
    system_services::{CallerId, PackageInfo, SeSecurityProfile, SystemServices},
    SecureElementService,
};

const DEBUG_BUILD_PROPERTY: &str = "ro.debuggable";
const PACKAGE_MANAGER_NATIVE_SERVICE: &str = "package_native";
const SE_SECURITY_PERSIST_PROFILE_PROPERTY: &str = "persist.service.seek";
const SE_SECURITY_PROFILE_PROPERTY: &str = "service.seek";
const VSTABLE_SECURE_ELEMENT_SERVICE: &str = "android.se.omapi.ISecureElementService/default";

fn main() -> Result<()> {
    initialize_logging();
    info!("SecureElementService is starting.");

    binder::ProcessState::start_thread_pool();

    let se_service = SecureElementService::new_native_binder(AndroidSystemServices::new_arc())?;
    binder::add_service(VSTABLE_SECURE_ELEMENT_SERVICE, se_service.as_binder())?;

    info!("Service added, joining threadpool");

    binder::ProcessState::join_thread_pool();
    Ok(())
}

#[derive(Clone, Debug)]
struct AndroidSystemServices {
    /// Cached copy of the IPackageManagerNative binder handle.
    package_manager: Arc<Mutex<Option<Strong<dyn IPackageManagerNative>>>>,
}

impl AndroidSystemServices {
    fn new_arc() -> Arc<dyn SystemServices> {
        Arc::new(AndroidSystemServices { package_manager: Arc::new(Mutex::new(None)) })
    }

    fn get_package_manager(&self) -> binder::Result<Strong<dyn IPackageManagerNative>> {
        let mut pm_opt = self.package_manager.lock().unwrap();
        if pm_opt.is_none() || !pm_opt.as_ref().unwrap().as_binder().is_binder_alive() {
            trace!("Getting PackageManagerNative if available");
            let pm_binder = binder::check_interface(PACKAGE_MANAGER_NATIVE_SERVICE);
            match pm_binder {
                Ok(pm_binder) => {
                    trace!("Got PackageManageraNative.");
                    pm_opt.replace(pm_binder);
                }
                Err(e) => {
                    info!("Error getting PackageManagerNative: {e} (normal during early boot).");
                    return Err(e.into());
                }
            }
        }
        Ok(pm_opt.as_ref().unwrap().clone())
    }
}

impl SystemServices for AndroidSystemServices {
    fn get_se_hal(&self, name: &str, wait: bool) -> binder::Result<Strong<dyn ISecureElement>> {
        let service_name = &build_service_name(name);

        // Only wait if asked and if the service is declared in the manifest.
        let wait = wait && binder::is_declared(service_name)?;

        if wait {
            debug!("Waiting for service {service_name}");
            Ok(binder::wait_for_interface(service_name)?)
        } else {
            debug!("Checking for service {service_name}");
            Ok(binder::check_interface(service_name)?)
        }
    }

    fn get_security_profile(&self) -> SeSecurityProfile {
        if is_debuggable_build() {
            let profile = rustutils::system_properties::read(SE_SECURITY_PROFILE_PROPERTY)
                .unwrap_or(None)
                .unwrap_or("useara usearf".to_owned());
            let profile = rustutils::system_properties::read(SE_SECURITY_PERSIST_PROFILE_PROPERTY)
                .unwrap_or(None)
                .unwrap_or(profile);

            let use_ara = profile.contains("useara");
            let full_access = profile.contains("fullaccess");

            SeSecurityProfile { use_ara, full_access }
        } else {
            SeSecurityProfile { use_ara: true, full_access: false }
        }
    }

    fn get_caller_package_info(&self) -> binder::Result<CallerId> {
        let caller_uid = binder::ThreadState::get_calling_uid().try_into().map_err(|uid| {
            binder::Status::new_exception_str(ILLEGAL_ARGUMENT, Some(&format!("Invalid UID {uid}")))
        })?;

        let package_manager = self.get_package_manager()?;
        trace!("Getting package info for uid {caller_uid}");
        let native_package_info = match package_manager.getPackageInfoForUid(caller_uid) {
            Ok(i) => i,
            Err(e) => {
                trace!("Got error {e}");
                return Err(e);
            }
        };
        trace!("Got package info: {native_package_info:?}");
        Ok(CallerId::ApplicationPackage(
            native_package_info
                .into_iter()
                .flatten()
                .flatten()
                .map(convert_native_package_info)
                .collect(),
        ))
    }
}

fn convert_native_package_info(info: PackageInfoNative) -> PackageInfo {
    let pkg_name = info.packageName;
    let cert_list = info.signingInfo.unwrap_or_default().apkContentSigners;
    PackageInfo::new(pkg_name, cert_list.into_iter().map(|cert| cert.signature))
}

fn build_service_name(name: &str) -> String {
    "android.hardware.secure_element.ISecureElement/".to_string() + name
}

#[cfg(feature = "trace")]
const DEBUGGABLE_LOG_LEVEL: log::LevelFilter = log::LevelFilter::Trace;
#[cfg(not(feature = "trace"))]
const DEBUGGABLE_LOG_LEVEL: log::LevelFilter = log::LevelFilter::Debug;

/// Set up logging.  By default, we log "info" and higher on user builds, and "debug" or higher on
/// userdebug and eng builds.
///
/// Debug logs should not expose sensitive data, i.e. don't log possibly-sensitive APDU contents
/// with "debug!".  It's fine to log non-sensitive APDU contents, such as SELECT APDUs.
///
/// Sensitive data can be logged with "trace!", because tracing is disabled unless the service is
/// build with feature "trace" in Android.bp, which may only be done in local developer builds.
fn initialize_logging() {
    let log_level =
        if is_debuggable_build() { DEBUGGABLE_LOG_LEVEL } else { log::LevelFilter::Info };

    android_logger::init_once(
        android_logger::Config::default()
            .with_tag("secure_element_service")
            .with_max_level(log_level)
            .with_log_buffer(android_logger::LogId::System)
            .format(|buf, record| {
                writeln!(
                    buf,
                    "{}:{} - {}",
                    record.file().unwrap_or("unknown"),
                    record.line().unwrap_or(0),
                    record.args()
                )
            }),
    );

    // Redirect panic messages to logcat.
    panic::set_hook(Box::new(|panic_info| {
        error!("{}", panic_info);
    }));
}

/// Returns true if we're running on a "debuggable" build (userdebug or eng).
fn is_debuggable_build() -> bool {
    rustutils::system_properties::read_bool(DEBUG_BUILD_PROPERTY, false).unwrap_or(false)
}
