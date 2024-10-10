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

use std::sync::{Arc, RwLock, RwLockReadGuard};

use android_se_omapi::aidl::android::se::omapi::{
    ISecureElementReader::ISecureElementReader,
    ISecureElementService::{BnSecureElementService, ISecureElementService},
};
use binder::{ExceptionCode::ILLEGAL_ARGUMENT, Result, Strong, ThreadState};
use log::{debug, info, trace};

use crate::{
    aidl_reader::AidlReader,
    system_services::SystemServices,
    utils::{create_exception_status, TraceResult},
};

const ESE_PREFIX: &str = "eSE";
const SIM_PREFIX: &str = "SIM";

/// SecureElementService implements ISecureElementService.
///
/// All of the actual implementation is in SeService, accessed through the RwLock for thread
///  safety.
pub struct SecureElementService {
    service: RwLock<SeService>,
}

impl SecureElementService {
    /// Write words
    pub fn new_native_binder(
        system_services: Arc<dyn SystemServices>,
    ) -> Result<Strong<dyn ISecureElementService>> {
        Ok(BnSecureElementService::new_binder(
            SecureElementService { service: SeService::new(system_services) },
            binder::BinderFeatures::default(),
        ))
    }

    fn immutable_service(&self) -> RwLockReadGuard<SeService> {
        self.service.read().unwrap()
    }
}

impl binder::Interface for SecureElementService {}

#[allow(non_snake_case)]
impl ISecureElementService for SecureElementService {
    fn getReaders(&self) -> Result<Vec<String>> {
        trace!(
            "ISecureElementService::getReaders called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid(),
        );
        self.immutable_service().get_readers().trace("getReaders")
    }

    fn getReader(&self, reader: &str) -> Result<Strong<dyn ISecureElementReader>> {
        trace!(
            "ISecureElementService::getReader called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid()
        );
        self.immutable_service().get_reader(reader).trace("getReader")
    }

    fn isNfcEventAllowed(
        &self,
        reader: &str,
        aid: Option<&[u8]>,
        package_names: Option<&[Option<String>]>,

        user_id: i32,
    ) -> Result<Option<Vec<bool>>> {
        trace!(
            "ISecureElementService::isNfcEventAllowed called by {}:{}",
            ThreadState::get_calling_uid(),
            ThreadState::get_calling_pid(),
        );
        self.immutable_service()
            .is_nfc_event_allowed(reader, aid, package_names, user_id)
            .trace("isNfcEventAllowed")
    }
}

/// SeService is the actual secure element service implementation.  It manages the readers,
/// including enumerating the available readers on startup.
struct SeService {
    ese_readers: Vec<Strong<dyn ISecureElementReader>>,
    sim_readers: Vec<Strong<dyn ISecureElementReader>>,
}

impl SeService {
    fn new(system_services: Arc<dyn SystemServices>) -> RwLock<SeService> {
        debug!("Enumerating readers");
        let ese_readers = enumerate_readers(ESE_PREFIX, system_services.clone());
        let sim_readers = enumerate_readers(SIM_PREFIX, system_services);
        debug!(
            "Done enumerating readers, found {} ESEs and {} SIMs",
            ese_readers.len(),
            sim_readers.len()
        );
        RwLock::new(SeService { ese_readers, sim_readers })
    }

    fn get_readers(&self) -> Result<Vec<String>> {
        let mut result = Vec::with_capacity(self.ese_readers.len() + self.sim_readers.len());
        for i in 0..self.ese_readers.len() {
            result.push(build_reader_name(ESE_PREFIX, i + 1));
        }
        for i in 0..self.sim_readers.len() {
            result.push(build_reader_name(ESE_PREFIX, i + 1));
        }
        Ok(result)
    }

    fn get_reader(&self, reader: &str) -> Result<Strong<dyn ISecureElementReader>> {
        let readers = match &reader[0..3] {
            ESE_PREFIX => Ok(&self.ese_readers),
            SIM_PREFIX => Ok(&self.sim_readers),
            _ => Err(create_invalid_reader_exception(reader)),
        }?;
        let reader_number =
            reader[3..].parse::<usize>().or(Err(create_invalid_reader_exception(reader)))?;
        trace!("Looking for {reader_number} in {readers:?}");
        Ok(readers.get(reader_number - 1).ok_or(create_invalid_reader_exception(reader))?.clone())
    }

    fn is_nfc_event_allowed(
        &self,
        _reader: &str,
        _aid: Option<&[u8]>,
        _package_names: Option<&[Option<String>]>,
        _user_id: i32,
    ) -> Result<Option<Vec<bool>>> {
        todo!()
    }
}

fn enumerate_readers(
    name_prefix: &str,
    system_services: Arc<dyn SystemServices>,
) -> Vec<Strong<dyn ISecureElementReader>> {
    let mut result = Vec::new();
    let mut index = 1;

    loop {
        let name = build_reader_name(name_prefix, index);
        info!("Checking if terminal {} is available (index: {index}).", &name);

        let require_sim = true;
        #[cfg(feature = "no_require_sim")]
        let require_sim = false;

        let require_ese = true;
        #[cfg(feature = "no_require_ese")]
        let require_ese = false;

        let wait = match name_prefix {
            SIM_PREFIX => index == 1 && require_sim,
            ESE_PREFIX => index == 1 && require_ese,
            _ => unreachable!(),
        };

        match AidlReader::new_native_binder(&name, wait, system_services.clone()) {
            Ok(reader) => {
                result.push(reader);
                index += 1;
                trace!("Added reader {name}");
            }
            Err(e) => {
                // TODO: Distinguish between "doesn't exist" and "binder error".
                info!("Got error {} checking terminal {}", e, name);
                return result;
            }
        }
    }
}

fn build_reader_name(name_prefix: &str, index: usize) -> String {
    name_prefix.to_string() + &index.to_string()
}

fn create_invalid_reader_exception(reader: &str) -> binder::Status {
    create_exception_status(ILLEGAL_ARGUMENT, &format!("Reader: {reader} not supported."))
}
