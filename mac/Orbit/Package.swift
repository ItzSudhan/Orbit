// swift-tools-version:6.0
import PackageDescription

let package = Package(
    name: "Orbit",
    platforms: [.macOS(.v15)],
    dependencies: [
        .package(path: "../OrbitCore"),
    ],
    targets: [
        .executableTarget(
            name: "Orbit",
            dependencies: [.product(name: "OrbitCore", package: "OrbitCore")],
            path: "Sources/Orbit",
            linkerSettings: [
                .linkedFramework("IOKit"),
                .linkedFramework("CoreBluetooth"),
                .linkedFramework("ServiceManagement"),
                .linkedFramework("SystemConfiguration"),
                .linkedFramework("Security"),
                .linkedLibrary("resolv"),
            ]
        ),
    ],
    swiftLanguageModes: [.v6]
)
