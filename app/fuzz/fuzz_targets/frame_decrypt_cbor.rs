#![no_main]

use libfuzzer_sys::fuzz_target;
use playx::jam::fuzz_frame_decrypt_and_decode;

fuzz_target!(|data: &[u8]| {
    fuzz_frame_decrypt_and_decode(data);
});
