# Rebranding

1. Edit `slackr.appName`, `slackr.applicationId`, `slackr.githubRepo` and `slackr.color.*` in `gradle.properties`. The app name, colors, `Brand.kt` (core), `web/brand.css` and the web manifest are generated from them.
2. Renaming changes the URL scheme, mDNS service and hotspot names (all from `Brand`): bump `Ports.PROTOCOL_VERSION` in `core/.../Protocol.kt`.
3. Replace `Slackr.svg` (keep the white background in its own `<g id="#ffffffff">` group) and run `tools/make-icons.sh`.
4. Rename the release asset prefix (`Slackr-`) in `.github/workflows/release.yml` and the CI artifact name; the updater only looks at the `-arm64.apk` / `-lite.apk` endings.
5. Update the README, `fastlane/metadata` and the signing secrets' names if you want them to match.
