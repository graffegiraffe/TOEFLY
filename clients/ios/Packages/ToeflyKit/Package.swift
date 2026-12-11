// swift-tools-version: 6.2
// TOEFLY iOS core: generated API clients, authentication, networking and the view models of the app
// (docs/12-implementation-plan.md phase 12). The macOS platform lets `swift test` run the unit tests without a
// simulator.
import PackageDescription

let package = Package(
    name: "ToeflyKit",
    platforms: [.iOS(.v26), .macOS(.v26)],
    products: [
        .library(name: "ToeflyCore", targets: ["ToeflyCore"]),
        .library(name: "ToeflyFeatures", targets: ["ToeflyFeatures"]),
    ],
    dependencies: [
        .package(url: "https://github.com/apple/swift-openapi-generator", exact: "1.14.4"),
        .package(url: "https://github.com/apple/swift-openapi-runtime", exact: "1.13.4"),
        .package(url: "https://github.com/apple/swift-openapi-urlsession", exact: "1.4.0"),
        .package(url: "https://github.com/apple/swift-http-types", exact: "1.8.0"),
    ],
    targets: [
        .target(
            name: "ProfileAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "PlanningAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "PracticeAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "AssessmentAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "SpeechAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "TutorAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "ContentAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "MockexamAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "VocabularyAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "ClassroomAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "BillingAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "NotificationAPI",
            dependencies: [.product(name: "OpenAPIRuntime", package: "swift-openapi-runtime")],
            plugins: [.plugin(name: "OpenAPIGenerator", package: "swift-openapi-generator")],
        ),
        .target(
            name: "ToeflyCore",
            dependencies: [
                "ProfileAPI",
                "PlanningAPI",
                "PracticeAPI",
                "AssessmentAPI",
                "SpeechAPI",
                "TutorAPI",
                "ContentAPI",
                "MockexamAPI",
                "VocabularyAPI",
                "ClassroomAPI",
                "BillingAPI",
                "NotificationAPI",
                .product(name: "OpenAPIRuntime", package: "swift-openapi-runtime"),
                .product(name: "OpenAPIURLSession", package: "swift-openapi-urlsession"),
                .product(name: "HTTPTypes", package: "swift-http-types"),
            ],
            // Item sets and audio of the in-memory backend (`-fixtures`): our own texts and TTS made with `say`.
            resources: [.copy("Resources/ItemSets"), .copy("Resources/Audio")],
        ),
        .target(name: "ToeflyFeatures", dependencies: ["ToeflyCore"]),
        .testTarget(
            name: "ToeflyKitTests",
            dependencies: [
                "ToeflyCore",
                "ToeflyFeatures",
                .product(name: "OpenAPIRuntime", package: "swift-openapi-runtime"),
                .product(name: "HTTPTypes", package: "swift-http-types"),
            ],
        ),
    ],
    swiftLanguageModes: [.v6],
)
