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

//! This module implements a simple TLV-BER parser, parsing a byte array and returning nested
//! [`Object`]s that represent the contents.  It does not define/implement standard ASN.1 types
//! (e.g. INTEGER, SEQUENCE, etc.) because they're not required by the ARA data structures.
//!
//! The reason this was written rather than using an existing crate, is that the existing options
//! parse TLV-DER, and diagnose and report non-canonical encodings.  The ARA rule set is TLV-BER
//! encoded, not TLV-DER, because canonicalization is not required.

use strum_macros::{Display, EnumIter};
use thiserror::Error;

/// Parse the provided buffer, returning an [`Object`] representing the parsed data and a slice
/// that references the unused portion of the buffer (if any; callers should probably assume that
/// a non-empty unused buffer means the input data was malformed).
#[allow(dead_code)]
pub fn parse(input: &[u8]) -> Result<(Object, &[u8]), TlvParseError> {
    parse_internal(input, &mut 0)
}

/// The parsed TLV data structure.
///
/// The content is simple: a [`Tag`] object that specifies the extracted tag, and a [`Value`] object
/// with the contained value.
#[derive(Debug, Clone)]
pub struct Object<'a> {
    tag: Tag,
    value: Value<'a>,
}

impl<'a> Object<'a> {
    #[cfg(test)]
    pub fn new(tag: Tag, value: Value<'a>) -> Self {
        Object { tag, value }
    }

    pub fn tag(&self) -> &Tag {
        &self.tag
    }

    pub fn content(&self) -> &Value {
        &self.value
    }

    pub fn get_content(self) -> Value<'a> {
        self.value
    }
}

/// Value represents the content of a TLV object, whether [`Value::Empty`], meaning the TLV value
/// was empty, [`Value::Constructed`], meaning the value consists of a set of zero or more
/// contained TLV objects, or [`Value::Primitive`], meaning the value does not contain other TLV
/// objects, but only some primitive content.  Primitive content is provided only as a byte array.
#[derive(Display, Debug, Clone)]
pub enum Value<'a> {
    Empty,
    Primitive(&'a [u8]),
    Constructed(Vec<Object<'a>>),
}

/// The set of supported tags.  Additional tags can be added if needed, though unknown tags are
/// handled cleanly as [`Tag::Unknown`].
#[derive(Display, Debug, Clone, EnumIter, PartialEq)]
pub enum Tag {
    AidRefDoSpecificApplet,
    AidRefDoImplicit,
    DeviceAppIdRefDo,
    ApduArDo,
    NfcArDo,
    RefDo,
    RefArDo,
    ArDo,
    PkgRefDo,
    ResponseRefreshTagDo,
    ResponseAllRefArDo,
    Unknown(Vec<u8>),
}

impl Tag {
    fn new(tag_val: &[u8]) -> Self {
        match tag_val {
            [0x4F] => Self::AidRefDoSpecificApplet,
            [0xC0] => Self::AidRefDoImplicit,
            [0xC1] => Self::DeviceAppIdRefDo,
            [0xCA] => Self::PkgRefDo,
            [0xD0] => Self::ApduArDo,
            [0xD1] => Self::NfcArDo,
            [0xE1] => Self::RefDo,
            [0xE2] => Self::RefArDo,
            [0xE3] => Self::ArDo,
            [0xDF, 0x20] => Self::ResponseRefreshTagDo,
            [0xFF, 0x40] => Self::ResponseAllRefArDo,
            tag_val => Self::Unknown(tag_val.to_vec()),
        }
    }

    pub fn bytes(&self) -> &[u8] {
        match self {
            Tag::AidRefDoImplicit => &[0xC0],
            Tag::AidRefDoSpecificApplet => &[0x4F],
            Tag::ApduArDo => &[0xD0],
            Tag::ArDo => &[0xE3],
            Tag::DeviceAppIdRefDo => &[0xC1],
            Tag::NfcArDo => &[0xD1],
            Tag::PkgRefDo => &[0xCA],
            Tag::RefArDo => &[0xE2],
            Tag::RefDo => &[0xE1],
            Tag::ResponseRefreshTagDo => &[0xDF, 0x20],
            Tag::ResponseAllRefArDo => &[0xFF, 0x40],
            Tag::Unknown(vec) => vec,
        }
    }

    fn is_constructed(&self) -> Result<bool, TlvParseError> {
        Ok(self.first_byte()? & 0x20 == 0x20)
    }

    fn first_byte(&self) -> Result<&u8, TlvParseError> {
        self.bytes().first().ok_or(TlvParseError::EmptyTagValue)
    }
}

#[derive(Debug, Error)]
pub enum TlvParseError {
    #[error("Parse buffer exhausted; needed {0} bytes, found {1}")]
    BufferInsufficient(usize, usize),
    #[error("Can't get class of empty tag value")]
    EmptyTagValue,
}

fn parse_internal<'a>(
    input: &'a [u8],
    offset: &mut usize,
) -> Result<(Object<'a>, &'a [u8]), TlvParseError> {
    let (tag, length, input) = parse_header(input, offset)?;

    if input.len() < length {
        return Err(TlvParseError::BufferInsufficient(length, input.len()));
    }

    let (content, remainder) = if length == 0 {
        (Value::Empty, input)
    } else if tag.is_constructed()? {
        let contents_buf = &input[..length];
        let remaining_buf = &input[length..];
        (parse_constructed_content(contents_buf, offset)?, remaining_buf)
    } else {
        (Value::Primitive(&input[..length]), &input[length..])
    };

    Ok((Object { tag, value: content }, remainder))
}

pub fn parse_header<'a>(
    input: &'a [u8],
    offset: &mut usize,
) -> Result<(Tag, /* length */ usize, &'a [u8]), TlvParseError> {
    let (tag, input) = parse_tag(input, offset)?;
    let (length, remainder) = parse_len(input, offset)?;

    Ok((tag, length, remainder))
}

fn parse_tag<'a>(input: &'a [u8], offset: &mut usize) -> Result<(Tag, &'a [u8]), TlvParseError> {
    if input.is_empty() {
        return Err(TlvParseError::BufferInsufficient(1, 0));
    }

    let (tag, remainder) = if input[0] & 0x1F != 0x1F {
        *offset += 1;
        (Tag::new(&input[0..1]), &input[1..])
    } else {
        parse_multi_byte_tag(input, offset)?
    };

    Ok((tag, remainder))
}

fn parse_multi_byte_tag<'a>(
    input: &'a [u8],
    offset: &mut usize,
) -> Result<(Tag, &'a [u8]), TlvParseError> {
    let mut pos = 0;
    while pos == 0 || input[pos] & 0x80 == 0x80 {
        pos += 1;
        if pos >= input.len() {
            return Err(TlvParseError::BufferInsufficient(pos, input.len()));
        }
    }
    pos += 1;
    *offset += pos;
    Ok((Tag::new(&input[..pos]), &input[pos..]))
}

fn parse_len<'a>(input: &'a [u8], offset: &mut usize) -> Result<(usize, &'a [u8]), TlvParseError> {
    if input.is_empty() {
        return Err(TlvParseError::BufferInsufficient(1, 0));
    }

    if input[0] & 0x80 == 0x00 {
        *offset += 1;
        Ok(((input[0] & 0x7F) as usize, &input[1..]))
    } else {
        parse_multi_byte_length(input, offset)
    }
}

fn parse_multi_byte_length<'a>(
    input: &'a [u8],
    offset: &mut usize,
) -> Result<(usize, &'a [u8]), TlvParseError> {
    let field_len = (input[0] & 0x7F) as usize;
    if input.len() < field_len + 1 {
        return Err(TlvParseError::BufferInsufficient(field_len + 1, input.len()));
    }

    let mut len: usize = 0;
    for b in &input[1..=field_len] {
        len = len * 256 + *b as usize;
    }
    *offset += field_len + 1;
    Ok((len, &input[1 + field_len..]))
}

fn parse_constructed_content<'a>(
    mut input: &'a [u8],
    offset: &mut usize,
) -> Result<Value<'a>, TlvParseError> {
    let mut objects = Vec::new();
    while !input.is_empty() {
        let (object, remaining_buf) = parse_internal(input, offset)?;
        input = remaining_buf;
        objects.push(object);
    }
    Ok(Value::Constructed(objects))
}

#[cfg(test)]
mod tests {
    use super::*;

    use anyhow::Result;
    use strum::IntoEnumIterator;

    #[test]
    fn parse_empty_tag() -> Result<()> {
        let data = [];
        let result = parse_tag(&data, &mut 0);
        assert!(result.is_err());

        Ok(())
    }

    #[test]
    fn unknown_tag() -> Result<()> {
        let data = [
            0x00, // Tag
            0x00, // Length
        ];

        let (tag, _unused_buf) = parse_tag(&data, &mut 0)?;
        assert_eq!(tag, Tag::Unknown(vec![0x00]));

        Ok(())
    }

    #[test]
    fn parse_empty_len() -> Result<()> {
        let data = [];
        let result = parse_len(&data, &mut 0);
        assert!(result.is_err());
        Ok(())
    }

    #[test]
    fn parse_short_buf() -> Result<()> {
        let data = [
            0x00, // Tag
            0x02, // Length - need two bytes
        ];

        let result = parse(&data);
        assert!(result.is_err());
        Ok(())
    }

    #[test]
    fn parse_rule_set_with_nop_rule() -> Result<()> {
        let data = [
            0xFF, 0x40, // Response-ALL-REF-AR-DO
            0x0D, // 13 bytes long
            0xE2, // REF-AR-DO tag
            0x0B, // 11 bytes long (6 REF-DO, 5 AR-DO)
            0xE1, // REF-DO tag
            0x04, // 4 bytes long
            0x4F, // AID-REF-DO tag
            0x00, // 0 bytes (empty AID)
            0xC1, // DeviceAppId-REF-DO tag
            0x00, // 0 bytes (empty device ID)
            0xE3, // AR-DO tag
            0x03, // 3 bytes long
            0xD0, // APDU-AR-DO tag
            0x01, // 1 byte long
            0x01, // 0x01 means ALWAYS allow.
        ];

        let tlv_obj = parse(&data)?;

        println!("{tlv_obj:#X?}");

        Ok(())
    }

    #[test]
    fn parse_short_multi_byte_tag() -> Result<()> {
        assert!(parse(&[0xFF]).is_err());
        Ok(())
    }

    #[test]
    fn test_tag_mappings() -> Result<()> {
        for tag in Tag::iter() {
            assert_eq!(Tag::new(tag.bytes()), tag);
        }
        Ok(())
    }

    #[test]
    fn test_incomplete_multi_byte_len() -> Result<()> {
        let data = [
            0x00, 0x82, // Length; should be followed by two bytes.
        ];

        let result = parse_header(&data, &mut 0);
        assert!(result.is_err());
        Ok(())
    }

    #[test]
    fn test_multi_byte_len() -> Result<()> {
        let data = [
            0x82, // Length field, two-byte value
            0x01, // Byte 1: 1 * 256
            0x01, // Byte 2: 1
            0xFF, // Extra byte; shouldn't be used.
        ];

        let (val, remaining_buf) = parse_len(&data, &mut 0)?;
        assert_eq!(val, 257);
        assert_eq!(remaining_buf, [0xFF]);

        Ok(())
    }

    #[test]
    fn test_error_in_constructed_object() -> Result<()> {
        let data = [
            Tag::RefDo.bytes()[0],                  // RefDo tag
            0x02,                                   // Length
            Tag::AidRefDoSpecificApplet.bytes()[0], // AidRefDo tag,
            0x82,                                   // Invalid length
        ];

        let result = parse(&data);
        assert!(result.is_err());
        Ok(())
    }
}
