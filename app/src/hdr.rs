//! HDR display detection (DXGI `IDXGIOutput6`) and libmpv tone-mapping / passthrough policy.

use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum HdrMode {
    #[default]
    Auto,
    Passthrough,
    ToneMapSdr,
}

impl HdrMode {
    pub const ALL: [HdrMode; 3] = [HdrMode::Auto, HdrMode::Passthrough, HdrMode::ToneMapSdr];

    pub fn label(self) -> &'static str {
        match self {
            HdrMode::Auto => "Auto (Screen)",
            HdrMode::Passthrough => "HDR Passthrough",
            HdrMode::ToneMapSdr => "Tone-map to SDR",
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct HdrRenderPolicy {
    pub passthrough: bool,
    pub target_colorspace_hint: &'static str,
    pub tone_mapping: &'static str,
    pub hdr_compute_peak: &'static str,
    pub gamut_mapping_mode: &'static str,
}

pub fn resolve_hdr_policy(mode: HdrMode, display_hdr_capable: bool) -> HdrRenderPolicy {
    let passthrough = match mode {
        HdrMode::Auto => display_hdr_capable,
        HdrMode::Passthrough => true,
        HdrMode::ToneMapSdr => false,
    };
    if passthrough {
        HdrRenderPolicy {
            passthrough: true,
            target_colorspace_hint: "yes",
            tone_mapping: "auto",
            hdr_compute_peak: "no",
            gamut_mapping_mode: "auto",
        }
    } else {
        HdrRenderPolicy {
            passthrough: false,
            target_colorspace_hint: "no",
            tone_mapping: "bt.2390",
            hdr_compute_peak: "yes",
            gamut_mapping_mode: "perceptual",
        }
    }
}

#[cfg(windows)]
pub fn detect_display_hdr_support() -> bool {
    use windows::core::Interface;
    use windows::Win32::Graphics::Dxgi::Common::DXGI_COLOR_SPACE_RGB_FULL_G2084_NONE_P2020;
    use windows::Win32::Graphics::Dxgi::{CreateDXGIFactory1, IDXGIFactory1, IDXGIOutput6};

    let Ok(factory) = (unsafe { CreateDXGIFactory1::<IDXGIFactory1>() }) else {
        return false;
    };
    let mut adapter_idx = 0u32;
    while let Ok(adapter) = unsafe { factory.EnumAdapters1(adapter_idx) } {
        let mut out_idx = 0u32;
        while let Ok(output) = unsafe { adapter.EnumOutputs(out_idx) } {
            if let Ok(output6) = output.cast::<IDXGIOutput6>() {
                if let Ok(desc) = unsafe { output6.GetDesc1() } {
                    if desc.ColorSpace == DXGI_COLOR_SPACE_RGB_FULL_G2084_NONE_P2020
                        || desc.MaxLuminance >= 400.0
                    {
                        return true;
                    }
                }
            }
            out_idx += 1;
        }
        adapter_idx += 1;
    }
    false
}

#[cfg(not(windows))]
pub fn detect_display_hdr_support() -> bool {
    false
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hdr_policy_passes_through_on_hdr_screens_and_tonemaps_on_sdr_screens() {
        let hdr_auto = resolve_hdr_policy(HdrMode::Auto, true);
        assert!(hdr_auto.passthrough);
        assert_eq!(hdr_auto.target_colorspace_hint, "yes");

        let sdr_auto = resolve_hdr_policy(HdrMode::Auto, false);
        assert!(!sdr_auto.passthrough);
        assert_eq!(sdr_auto.target_colorspace_hint, "no");
        assert_eq!(sdr_auto.tone_mapping, "bt.2390");
        assert_eq!(sdr_auto.hdr_compute_peak, "yes");

        let forced_sdr = resolve_hdr_policy(HdrMode::ToneMapSdr, true);
        assert!(!forced_sdr.passthrough);
        assert_eq!(forced_sdr.gamut_mapping_mode, "perceptual");

        let forced_hdr = resolve_hdr_policy(HdrMode::Passthrough, false);
        assert!(forced_hdr.passthrough);
        assert_eq!(forced_hdr.target_colorspace_hint, "yes");
    }
}
