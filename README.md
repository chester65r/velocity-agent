# Velocity Agent — Legacy Reference

This repository is retained as a historical prototype and is **not the primary app**.

The active product is [Saudi Job Navigator](https://github.com/chester65r/saudi-job-navigator). Its integration branch contains the shared Foundry/Gemini provider layer and is the source of truth for continued Android development.

## Safety and privacy state

- User profile details have been removed from the current source tree. Configure personal details only inside the primary app's private profile.
- The committed `vault.json` is removed from this branch; do not restore personal data or API keys to source control.
- The Accessibility service is inert and no longer registered in the manifest.
- The notification listener that collected OTP notification contents is removed and no longer registered.
- This prototype's Gradle layout is incomplete and has not been build-verified. Do not use it to produce a release APK.

Do not rewrite published history as part of routine maintenance. Removing a file from this branch does not erase its earlier copies from Git history.
