// swift-tools-version: 6.2
import PackageDescription

// Atube's YouTube calls, parsers and pure logic: Foundation only, so `swift run atube-check` runs on the Mac without a simulator.
let package = Package(
    name: "AtubeCore",
    defaultLocalization: "en",
    platforms: [.iOS(.v26), .macOS(.v15)],
    products: [.library(name: "AtubeCore", targets: ["AtubeCore"])],
    targets: [
        .target(name: "AtubeCore"),
        .executableTarget(name: "atube-check", dependencies: ["AtubeCore"], path: "Sources/AtubeCheck"),
    ]
)
