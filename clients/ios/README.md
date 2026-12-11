# TOEFLY iOS

Native SwiftUI client for iOS 26 (docs/12-implementation-plan.md, phase 12). Swift 6, `@Observable` MVVM, Liquid
Glass only on the chrome, the simulator only (no paid Apple developer account).

## Layout

| Path | What |
|---|---|
| `Toefly/` | App target: composition root, screens, design system (`DesignSystem/Tokens.swift`, `Components/`), assets |
| `ToeflyUITests/` | XCUITest per story (`test_AC_…`), accessibility audits and light/dark/AX3 screenshots |
| `Packages/ToeflyKit/` | Swift package: generated API clients, authentication, networking, view models and their tests |
| `Packages/ToeflyKit/Sources/<Service>API` | `swift-openapi-generator` clients of profile, planning, practice, assessment, speech, tutor-agent, content, mockexam, vocabulary, classroom, billing and notification; `openapi.yaml` is a link to (profile) or a normalized copy of `services/<svc>/src/main/openapi/` |
| `project.yml` | XcodeGen spec; `Toefly.xcodeproj` is generated from it and committed |
| `scripts/generate-color-assets.py` | Writes the color sets (light and dark) from the design tokens of docs/07 §2.1–2.3 |

## Run

```bash
open clients/ios/Toefly.xcodeproj
```

Run the `Toefly` scheme on an iPhone 17 Pro simulator. By default the app signs in at the local Keycloak realm
`toefly` (`http://localhost:8180`) and calls api-gateway (`http://localhost:8080`) from the Compose stack. Without the
stack, add launch arguments in the scheme:

| Argument | Effect |
|---|---|
| `-fixtures new-student` · `mid-onboarding` · `onboarded` · `with-plan` · `exam-in-progress` · `tutor` | In-memory backend and identity provider (`exam-in-progress`: a mock exam left in Listening, the runner opens at launch; `tutor`: the tutor workspace with two students and a draft week) |
| `-signedIn` | Start with a stored session |
| `-authOutcome cancel` | The sign-in sheet is cancelled |
| `-expireSession` | The refresh token is rejected right after launch |
| `-appleSignInEnabled` | Treat the Keycloak `apple` provider as configured |
| `-stubSpeech` | Silent microphone and prompts instead of AVFoundation (UI tests: the simulator has no microphone) |
| `-speechTimeScale 0.1` | Shorter Speaking recording windows (UI tests) |
| `-appearance dark` | Dark or light theme regardless of the simulator (UI test screenshots) |
| `-stubStore` | An App Store that buys without StoreKit (UI tests that run without the StoreKit test session) |
| `-systemNotifications` | Ask iOS for the notification permission in fixtures (the push UI test); other fixture runs never show the alert |

## Test

```bash
cd clients/ios/Packages/ToeflyKit && swift test --enable-code-coverage
```

```bash
cd clients/ios && xcodebuild test -project Toefly.xcodeproj -scheme Toefly -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -skipPackagePluginValidation
```

ToeflyKit also builds and tests on Linux with Swift 6.4 ([swiftly](https://www.swift.org/install/linux/)): the
Keychain store and CryptoKit stay Apple-only behind `#if canImport`, and Linux uses `FoundationNetworking` and a small
SHA-256 for PKCE. The app and the UI tests need Xcode; `ci-ios.yml` also runs on pushes of `feat/12*` branches and
keeps the UI test screenshots as the `ios-screenshots` artifact (`gh run download <run> -n ios-screenshots`).

Push without an APNs key: the simulator gets no APNs token, so the app registers a demo token `simulator-<hex>` with
`POST /devices`; notification-service then writes `.apns` files that `xcrun simctl push booted app.toefly.ios <file>`
shows. Links of notifications also open from `xcrun simctl openurl booted toefly://weeks/3`. The push UI test needs
`python3 scripts/push-relay.py` running on the Mac (ci-ios starts it).

StoreKit 2 runs on the local `StoreKit/Products.storekit` (product `app.toefly.pro.monthly`), set in the Run action of
the scheme; billing-service checks the JWS against the StoreKit Testing certificate (`APP_STORE_ROOT_CERTIFICATE`).

After changing `project.yml`, run `xcodegen generate`; after changing a color token, run
`python3 scripts/generate-color-assets.py`. `swiftformat .` and `swiftlint --strict` run in the pre-commit hook and CI.
