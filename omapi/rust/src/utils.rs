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

use std::error::Error;

use android_se_omapi::aidl::android::se::omapi::{
    ISecureElementChannel::ISecureElementChannel, ISecureElementReader::ISecureElementReader,
    ISecureElementSession::ISecureElementSession,
};
use binder::{self, ExceptionCode, Result, Strong};

pub enum ServiceSpecificException {
    IoError = 1,
    NoSuchElement = 2,
    SecureElementNotPresent = 3,
    SecureElementNotConnected = 4,
}

pub fn service_specific_exception<T>(error: ServiceSpecificException, message: &str) -> Result<T> {
    Err(binder::Status::new_service_specific_error_str(error as i32, Some(message)))
}

pub fn binder_exception<T>(exception_code: ExceptionCode, message: &str) -> Result<T> {
    Err(create_exception_status(exception_code, message))
}

pub fn create_exception_status(exception_code: ExceptionCode, message: &str) -> binder::Status {
    binder::Status::new_exception_str(exception_code, Some(message))
}

/// An object that provides a string for tracing.
trait Traceable {
    #[cfg(feature = "trace")]
    fn trace_string(&self) -> String;
}

/// Provide an easy way to trace Traceable values.
pub trait TraceResult {
    /// Trace self, adding context string, and returns self, for additional processing.
    fn trace(self, context: &str) -> Self;
}

/// binder::Result<T> is the main thing we want to trace.
// impl<T> TraceResult for Result<T>
// where
//     T: Traceable,
// {
//     fn trace(self, context: &str) -> Self {
//         #[cfg(feature = "trace")]
//         log::trace!(
//             "{context} result: {}",
//             match self.as_ref() {
//                 Ok(v) => format!("Ok({})", v.trace_string()),
//                 Err(e) => format!("Err({e:?})"),
//             }
//         );
//         self
//     }
// }

impl<T, E> TraceResult for std::result::Result<T, E>
where
    T: Traceable,
    E: Error,
{
    fn trace(self, _context: &str) -> Self {
        #[cfg(feature = "trace")]
        log::trace!(
            "{_context} result: {}",
            match self.as_ref() {
                Ok(v) => format!("Ok({})", v.trace_string()),
                Err(e) => format!("Err({e:?})"),
            }
        );
        self
    }
}

impl<T> Traceable for Option<T>
where
    T: Traceable,
{
    #[cfg(feature = "trace")]
    fn trace_string(&self) -> String {
        match self {
            None => "None".to_string(),
            Some(v) => format!("Some({})", v.trace_string()),
        }
    }
}

impl Traceable for Vec<u8> {
    #[cfg(feature = "trace")]
    fn trace_string(&self) -> String {
        hex::encode(self)
    }
}

macro_rules! trace_debug {
    ($t:ty) => {
        impl Traceable for $t {
            #[cfg(feature = "trace")]
            fn trace_string(&self) -> String {
                format!("{self:?}")
            }
        }
    };
}

trace_debug!(());
trace_debug!(bool);
trace_debug!(String);
trace_debug!(Strong<dyn ISecureElementChannel>);
trace_debug!(Strong<dyn ISecureElementReader>);
trace_debug!(Strong<dyn ISecureElementSession>);
trace_debug!(Vec<bool>);
trace_debug!(Vec<String>);
