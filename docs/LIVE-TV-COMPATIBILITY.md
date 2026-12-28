# StreamBridge Live TV compatibility

Compatibility targets are channel catalogue import, stream resolution, tuning and actual decoded playback. A parser passing a unit test does not prove playback against a provider's production service.

## Supported inputs and new coverage

- Existing M3U / M3U8 (remote or local, including extensionless and PHP list endpoints), direct HLS manifests, Xtream Codes and Stalker Portal with authorized credentials, TV add-on catalogs.
- New XSPF playlist XML, OTC static JSON channels, named TXT lists and Enigma2 IPTV bouquet URL entries. Static metadata, category, channel numbers, logos, HTTP headers and EPG addresses are preserved where the format provides them. XSPF DTDs/external entities are not expanded.
- M3U changes: logo prefixes, semicolon-separated guide URLs, channel number/ID aliases, explicit catch-up disable, format hints, JSON header decoding that retains literal tokens, and additional attribute headers.
- Direct stream mode stores and tunes a single channel without downloading the stream as a playlist. Known DASH, TS, MP4 and non-HTTP stream addresses are routed directly; choose Add direct stream for extensionless single-channel addresses. HLS lists are distinguished from channel catalogs.
- Android engine Auto routes compatible RTMP, RTSPS, RTP and UDP to libmpv, Media3 for HTTP/HTTPS and RTSP. Existing optional error failover remains active, explicit engine choice is honored, licensed DRM is kept on the appropriate engine.

## Validation

The compatibility tests use generated, non-sensitive local fixtures. Android instrumentation imports and tunes XSPF, OTC, TXT and a direct HTTP stream, requires a decoded advancing video clock and verifies an OTC request header reaches the player. The reference navigation fixture checks direct category chips and the inline Sports tab; extra capabilities remain accessible through a compact menu.

## Verification and known gaps

- Actual production playback varies with network, authorization, codecs, device decoder support, header requirements and provider licensing.
- Provider-specific WebOS/Tizen XML, remote nested playlist indexes, dynamically resolved OTC attributes, OTV media libraries, regional guide encodings and encrypted proprietary schemes are not yet proven. Add controlled representative fixtures and implement missing variations rather than claiming universal support.
- No access-control bypass or automatic cross-origin credential forwarding is introduced. No merge, public release or production credential changes are part of the test work.
