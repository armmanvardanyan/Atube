import Foundation

// `swift run atube-check` runs the offline checks; `swift run atube-check live` adds the live YouTube ones.
var passed = 0
for (name, f) in logic {
    current = name
    let before = failures
    do { try f() } catch { failures += 1; print("  ✘ \(name): \(error)") }
    if failures == before { passed += 1 }
}
print("logic: \(passed)/\(logic.count) passed")
if CommandLine.arguments.contains("live") {
    var livePassed = 0
    for (name, f) in live {
        current = name
        let before = failures
        do { try await f() } catch { failures += 1; print("  ✘ \(name): \(error)") }
        if failures == before { livePassed += 1 }
    }
    print("live: \(livePassed)/\(live.count) passed")
}
exit(failures == 0 ? 0 : 1)
