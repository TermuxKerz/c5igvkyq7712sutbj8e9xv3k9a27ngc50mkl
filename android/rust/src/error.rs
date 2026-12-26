use std::fmt;

pub type Result<T> = std::result::Result<T, CoreError>;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum CoreError {
    /// Input exceeded a configured size/count limit. `what` names the limit.
    TooLarge {
        what: &'static str,
        limit: usize,
    },
    /// Malformed XML; `offset` is the byte position in the input.
    Xml {
        offset: usize,
        message: String,
    },
    /// DOCTYPE with ENTITY declarations is refused (XXE / entity expansion).
    ForbiddenEntity,
    InvalidEasing(String),
    InvalidKeyLength(usize),
    InvalidNonceLength(usize),
    /// Pack bytes do not match the expected container format.
    BadPackFormat(&'static str),
    /// Authentication failed (GCM tag or HMAC mismatch). Deliberately vague:
    /// callers must not learn which check failed.
    AuthenticationFailed,
}

impl fmt::Display for CoreError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            CoreError::TooLarge { what, limit } => {
                write!(f, "input too large: {what} exceeds limit {limit}")
            }
            CoreError::Xml { offset, message } => {
                write!(f, "xml error at byte {offset}: {message}")
            }
            CoreError::ForbiddenEntity => {
                write!(f, "xml DOCTYPE ENTITY declarations are not allowed")
            }
            CoreError::InvalidEasing(spec) => write!(f, "invalid easing spec: {spec:?}"),
            CoreError::InvalidKeyLength(n) => write!(f, "invalid key length: {n} bytes"),
            CoreError::InvalidNonceLength(n) => write!(f, "invalid nonce length: {n} bytes"),
            CoreError::BadPackFormat(why) => write!(f, "bad effect-pack format: {why}"),
            CoreError::AuthenticationFailed => write!(f, "authentication failed"),
        }
    }
}

impl std::error::Error for CoreError {}
