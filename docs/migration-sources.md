# One-Way Frontend Migration Record

Source: public ClassCue-AI, commit `4e1362cc60f84088822470fb169465bbacd0c89f`
(2026-10-22). No Windows source path is a build, test or runtime input.
All destination files are independent Android-owned copies.

| Source | Destination | Adaptation |
| --- | --- | --- |
| `frontend/src/utils.ts` | `src/utils.ts` | Preserve formatting, nullable jump-time, capture and filtering behavior; Android string IDs and exclusion fields; finite input protection. |
| `frontend/src/utils.test.ts` | `src/utils.test.ts` | Independent synthetic vectors; no Windows imports or fixtures. |
| `frontend/src/components/MarkerTimeEditor.tsx` | `src/components/MarkerTimeEditor.tsx` | Pure callback persistence, Android marker types, 48px controls, no shortcut hook. |
| `frontend/src/components/MarkerImportanceControl.tsx` | `src/components/MarkerImportanceControl.tsx` | Pure local persistence callback; original three importance meanings, failure and double-submit behavior. |
| `frontend/src/theme.css`, `review.css`, `styles.css` | `src/styles.css` | Reviewed token / interaction reference, new responsive layout; no bulk stylesheet copy. |
| `assets/app-icon.png` | `public/brand/app-icon.png` | Binary product-identity copy; artwork caveat in brand specification. |
| Android-owned `public/brand/app-icon.png` | Android `res/mipmap-*` launcher images | Pillow Lanczos resampling; square / circular legacy icons, transparent adaptive foreground; no new artwork or model generation. |
| `frontend/public/fonts/` | `public/fonts/` | Complete Noto Sans SC font with original SIL OFL and source README. |

Not migrated: App entry, HTTP client, backend requests, desktop bridge, processing,
ASR, AI configuration, audio WebSocket chain, announcements, updater, experiments,
external demo video, Windows storage or databases.

Tests are executed from this repository only. Verification results are recorded
in the implementation handoff; no browser test is evidence of Android decoding.

## Frontend Verification (2026-10-22)

- Production TypeScript / Vite build passed.
- 35 isolated frontend tests passed: helper boundaries, callback-only marker
  persistence and failures, local-player metadata / navigation / errors,
  native argument mapping, subtitle pagination, same-video import refresh,
  background / five-second saves, viewed-session recovery, cancelled
  reassociation, and explicitly synthetic preview behavior.
- Complete-review browser acceptance passed at 1280x800, 900x1200, 600x900 and
  390x844 using a temporary localhost server and an isolated headless Edge context.
- Exercised library, new group, package preview / confirmation, opening review,
  zero-result schemes, importance, edited positioning, exclusion / undo, viewed
  filters, caption size, narrow-window subtitle switching, search navigation,
  reload recovery, and explicit-leave session clearing. No horizontal overflow,
  page errors or failed resource responses. Fixed icon-only mobile action names
  and list position after mode/filter switches.
- The optional duration warning is displayed without changing `canImport`;
  synthetic acceptance verifies that a warning alone does not disable import.
- Local evidence: `.runtime/qa/`, intentionally not shipped or committed.
- OPPO Pad 3 real-device review verified offline playback, compact marker cards,
  24px importance swatches in 48px touch targets, top-right importance layout,
  floating captions and the pale layered library palette. The installed debug
  APK was verified against the local build hash.
- Browser media playback was disabled and labeled synthetic. Android decoder,
  permission and byte-range validation remain separate native acceptance work.
- Full review assembly began only after the main agent reported successful P1
  device playback / seek / speed / cold-start validation. Final APK acceptance
  remains separate from this browser test record.

## Source License

MIT License

Copyright (c) 2026 Classroom Knowledge Point Locator contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
