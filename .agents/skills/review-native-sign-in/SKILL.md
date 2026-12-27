---
name: review-native-sign-in
description: Assess Android or iOS sign-in changes, callback registration, app links, provider choices and account transitions using an approved configuration matrix and sanitized evidence.
---

# Review native sign-in

Read the project's approved authentication decisions and compare actual build variants with the provider registration matrix. This is a review procedure. Do not create clients or read credentials.

- Trace the selected provider, environment and grant type. Distinguish user sign-in from a backend service identity or a tool's own authorization.
- Match Android application IDs and delivered signing certificates, including store signing where applicable. Match iOS bundle, team and link entitlements. Match exact callback origins, paths, environments and the selected client. Successful domain association requests alone cannot establish device behavior.
- For native OAuth authorization-code flows check the approved SDK, external browser, PKCE, request binding and exact redirect handling. Confirm that the server validates issuer, audience and appropriate nonce. Keep client secrets out of apps. Review [RFC 8252](https://www.rfc-editor.org/rfc/rfc8252) and [RFC 9700](https://www.rfc-editor.org/rfc/rfc9700) alongside the provider's current requirements.
- Ask the executor for synthetic tests covering success, cancellation, expired state, wrong environment, repeat callback, account replacement, sign-out and interrupted registration. Review whether logs, screenshots, local buffers and diagnostics retain sensitive content after these transitions.
- Report platform, build, environment, evidence references and missing checks. Use a separate operator checklist for provider setup, consent, credentials and production release. Never include codes, tokens, email addresses or raw provider responses in the verdict.
