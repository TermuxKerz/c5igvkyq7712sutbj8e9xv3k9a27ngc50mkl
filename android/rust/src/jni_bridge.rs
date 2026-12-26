//! JNI entry points matching `com.youmotion.dev.RustBridge` (RustBridge.kt).
//!
//! Safety rules for every function here:
//! - arguments are null/size checked before conversion,
//! - the body runs inside `catch_unwind` so a Rust panic returns a
//!   sentinel (null / NaN / false) instead of aborting the app,
//! - crypto failures return null/false with no distinguishing detail.

use crate::cache::CacheBudget;
use crate::easing::Easing;
use crate::{pack, summary};
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jbyteArray, jfloat, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::ptr;
use zeroize::Zeroizing;

const MAX_XML_BYTES: usize = 16 * 1024 * 1024;
/// Easing specs and pack ids are tiny; do not let them ride the XML cap.
const MAX_SPEC_BYTES: usize = 4096;

fn guard<T, F: FnOnce() -> T>(fallback: T, body: F) -> T {
    catch_unwind(AssertUnwindSafe(body)).unwrap_or(fallback)
}

fn java_string(env: &mut JNIEnv<'_>, input: &JString<'_>) -> Option<String> {
    java_string_capped(env, input, MAX_XML_BYTES)
}

fn java_string_capped(env: &mut JNIEnv<'_>, input: &JString<'_>, max: usize) -> Option<String> {
    if input.is_null() {
        return None;
    }
    // A failed conversion may leave a pending Java exception; returning a
    // value with one pending is undefined behaviour for the caller, so
    // always clear before falling back to a sentinel.
    let text: String = match env.get_string(input) {
        Ok(t) => t.into(),
        Err(_) => {
            let _ = env.exception_clear();
            return None;
        }
    };
    if text.len() > max {
        return None;
    }
    Some(text)
}

fn return_string(env: &mut JNIEnv<'_>, text: &str) -> jstring {
    match env.new_string(text) {
        Ok(s) => s.into_raw(),
        Err(_) => {
            let _ = env.exception_clear();
            ptr::null_mut()
        }
    }
}

fn java_bytes(env: &mut JNIEnv<'_>, input: &JByteArray<'_>, max_len: usize) -> Option<Vec<u8>> {
    if input.is_null() {
        return None;
    }
    let len = match env.get_array_length(input) {
        Ok(l) => l,
        Err(_) => {
            let _ = env.exception_clear();
            return None;
        }
    };
    if len < 0 || len as usize > max_len {
        return None;
    }
    match env.convert_byte_array(input) {
        Ok(v) => Some(v),
        Err(_) => {
            let _ = env.exception_clear();
            None
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_youmotion_dev_RustBridge_nativeVersion(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jstring {
    guard(ptr::null_mut(), || return_string(&mut env, crate::VERSION))
}

#[no_mangle]
pub extern "system" fn Java_com_youmotion_dev_RustBridge_nativeParseSummary(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    xml: JString<'_>,
) -> jstring {
    guard(ptr::null_mut(), || {
        let Some(xml) = java_string(&mut env, &xml) else {
            return return_string(
                &mut env,
                &summary::error_json("xml kosong atau terlalu besar"),
            );
        };
        let json = crate::parse_summary_json(&xml);
        return_string(&mut env, &json)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_youmotion_dev_RustBridge_nativeValidate(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    xml: JString<'_>,
) -> jstring {
    guard(ptr::null_mut(), || {
        let Some(xml) = java_string(&mut env, &xml) else {
            return return_string(
                &mut env,
                &summary::error_json("xml kosong atau terlalu besar"),
            );
        };
        let json = crate::validate_json(&xml);
        return_string(&mut env, &json)
    })
}

/// Returns NaN for an invalid easing spec so Kotlin can fall back to linear.
#[no_mangle]
pub extern "system" fn Java_com_youmotion_dev_RustBridge_nativeEvalEasing(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    spec: JString<'_>,
    t: jfloat,
) -> jfloat {
    guard(f32::NAN, || {
        let Some(spec) = java_string_capped(&mut env, &spec, MAX_SPEC_BYTES) else {
            return f32::NAN;
        };
        match Easing::parse(&spec) {
            Ok(easing) => easing.eval(t),
            Err(_) => f32::NAN,
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_youmotion_dev_RustBridge_nativeCacheBudgetJson(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    total_ram_mb: jlong,
    low_ram_device: jboolean,
) -> jstring {
    guard(ptr::null_mut(), || {
        let ram_mb = if total_ram_mb > 0 {
            total_ram_mb as u64
        } else {
            0
        };
        let budget = CacheBudget::for_device(ram_mb, low_ram_device == JNI_TRUE);
        return_string(&mut env, &budget.to_json())
    })
}

/// Decrypt an effect pack; null on any failure (format, key, tampering).
#[no_mangle]
pub extern "system" fn Java_com_youmotion_dev_RustBridge_nativeDecryptPack(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    key: JByteArray<'_>,
    pack_id: JString<'_>,
    data: JByteArray<'_>,
) -> jbyteArray {
    guard(ptr::null_mut(), || {
        let Some(key) = java_bytes(&mut env, &key, pack::KEY_LEN).map(Zeroizing::new) else {
            return ptr::null_mut();
        };
        let Some(pack_id) = java_string_capped(&mut env, &pack_id, MAX_SPEC_BYTES) else {
            return ptr::null_mut();
        };
        let Some(data) = java_bytes(&mut env, &data, pack::MAX_PACK_BYTES + 64) else {
            return ptr::null_mut();
        };
        match pack::decrypt_pack(&key, &pack_id, &data) {
            Ok(plain) => match env.byte_array_from_slice(&plain) {
                Ok(array) => array.into_raw(),
                Err(_) => {
                    let _ = env.exception_clear();
                    ptr::null_mut()
                }
            },
            Err(_) => ptr::null_mut(),
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_youmotion_dev_RustBridge_nativeVerifyHmac(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    key: JByteArray<'_>,
    data: JByteArray<'_>,
    expected: JByteArray<'_>,
) -> jboolean {
    guard(JNI_FALSE, || {
        let (Some(key), Some(data), Some(expected)) = (
            java_bytes(&mut env, &key, 1024).map(Zeroizing::new),
            java_bytes(&mut env, &data, pack::MAX_PACK_BYTES),
            java_bytes(&mut env, &expected, 64),
        ) else {
            return JNI_FALSE;
        };
        if pack::verify_hmac_sha256(&key, &data, &expected) {
            JNI_TRUE
        } else {
            JNI_FALSE
        }
    })
}
