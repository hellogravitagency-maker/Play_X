# Terms and Conditions — GX Player

**Effective Date:** December 15, 2026  
**Publisher & Copyright Holder:** Gravit  

By downloading, installing, copying, or using **GX Player** (Windows Desktop or Android) or any companion service provided under the **GX Jam** / **Gravit** name (collectively, the **"Software"**), you agree to be bound by these Terms and Conditions (**"Terms"**). If you do not agree, do not install or use the Software.

---

## 1. Ownership and Intellectual Property
- **Copyright:** The Software and all original source code, user interfaces, visual design tokens, graphics, logos, icons, native libraries (`gx_crypto`, `gx_jam`), documentation, and binaries are owned by **Gravit** and protected by copyright and intellectual property laws. **Copyright © 2026 Gravit. All rights reserved.**
- **Trademarks:** **Gravit**, **GX Player**, and **GX Jam** marks and associated logos are trademarks or brand identifiers of Gravit. You may not use Gravit trademarks in a manner that suggests endorsement without prior written permission.
- **Third-Party Software:** Certain open-source components incorporated into or dynamically linked by the Software remain subject to their respective third-party licenses as described in [`NOTICE`](NOTICE).

## 2. License Grant & Restrictions
Subject to your compliance with these Terms, Gravit grants you a limited, non-exclusive, non-transferable, revocable license to install and use GX Player on devices you own or control for lawful personal or internal evaluation playback and media management. You agree **not** to:
1. Redistribute, sell, rent, lease, sublicense, or commercially exploit proprietary GX Player builds or assets without written authorization from Gravit.
2. Circumvent or tamper with cryptographic update signature checks (`Ed25519` desktop manifests or Android APK signing verification), Private Vault protections, or Jam end-to-end encryption safeguards.
3. Impersonate Gravit or distribute modified installers bearing Gravit signatures or branding.

## 3. User-Provided Content, Link Downloader & Lawful Use
- GX Player is a neutral local media player and utility tool. Gravit does not host, curate, index, or distribute third-party videos or streams.
- **Your Responsibility:** Features including network stream playback, SMB/WebDAV/DLNA shares browsing, local status inspection, and the Universal Link Downloader operate solely on URLs, files, or servers explicitly selected by you. You represent and warrant that you own or hold all necessary rights, permissions, or statutory exceptions for any media you play, copy, download, transcode, share, or store using GX Player.
- **Prohibited Uses:** You must not use GX Player to bypass technological protection measures (DRM), violate copyright or neighboring rights, harvest private content without authorization, or violate third-party platform terms or applicable laws.

## 4. GX Jam (Watch Together)
- GX Jam connects users via peer-to-peer WebRTC/LAN channels or encrypted relays using user-initiated room codes and friend invites.
- Room hosts control playback, participant access, queues, and optional local file streaming (`Stream Direct`). Hosts and participants are solely responsible for ensuring they have the right to synchronize or stream media within a room and for honoring participant privacy.
- Gravit does not monitor E2EE room contents and may rate-limit or expire ephemeral signaling rooms automatically (currently 10-minute room allocation windows and 5-minute invite expiration).

## 5. Private Vault, Recycle Bin & Local Data Responsibility
- Private Vault and Recycle Bin are local storage utilities protected on-device via Windows DPAPI or Android Keystore / biometric authentication.
- **No Cloud Recovery:** Gravit does not store your Private Vault files, PINs, cryptographic keys, or deleted Recycle Bin items on Gravit servers. Uninstalling GX Player, clearing app data, losing device access, or emptying Recycle Bin may result in permanent, irreversible loss of local files or metadata. Maintain independent backups of important media.

## 6. Software Updates & Security
- GX Player checks for official updates via GitHub Releases and cryptographically verified update manifests (`version.json` + `version.json.sig` via Ed25519 on Windows; matching APK signing certificate + SHA-256 verification on Android). Mandatory security updates may require installation before continued use of update-gated or online features.

## 7. Disclaimer of Warranties
TO THE MAXIMUM EXTENT PERMITTED BY APPLICABLE LAW, THE SOFTWARE IS PROVIDED **"AS IS"** AND **"AS AVAILABLE"** WITHOUT WARRANTIES OF ANY KIND, WHETHER EXPRESS, IMPLIED, OR STATUTORY, INCLUDING IMPLIED WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE, TITLE, NON-INFRINGEMENT, OR UNINTERRUPTED / ERROR-FREE OPERATION.

## 8. Limitation of Liability
TO THE MAXIMUM EXTENT PERMITTED BY APPLICABLE LAW, IN NO EVENT SHALL GRAVIT BE LIABLE FOR ANY INDIRECT, INCIDENTAL, SPECIAL, CONSEQUENTIAL, EXEMPLARY, OR PUNITIVE DAMAGES, OR ANY LOSS OF DATA, MEDIA FILES, PROFITS, OR GOODWILL ARISING OUT OF OR RELATED TO YOUR USE OR INABILITY TO USE THE SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGES. GRAVIT'S TOTAL AGGREGATE LIABILITY SHALL NOT EXCEED THE AMOUNT YOU PAID GRAVIT FOR THE SOFTWARE IN THE TWELVE (12) MONTHS PRECEDING THE CLAIM (OR ZERO DOLLARS IF FREE).

## 9. Indemnification
You agree to indemnify and hold harmless Gravit from claims, damages, liabilities, and expenses arising out of your misuse of the Software, content you stream or download, or breach of these Terms or applicable law.

## 10. Governing Law, Changes & Contact
- These Terms may be updated with future releases of GX Player. Continued use after an update constitutes acceptance of the revised Terms.
- For legal, copyright, DMCA, or policy inquiries, contact **Gravit** via the official repository (`https://github.com/hellogravitagency-maker/Play_X`) or Gravit support channels.
