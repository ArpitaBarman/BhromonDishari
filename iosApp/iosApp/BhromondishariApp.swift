import ComposeApp
import MapLibre
import SwiftUI

@main
struct BhromondishariApp: App {
    init() {
        let session = URLSessionConfiguration.default
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.0"
        session.httpAdditionalHeaders = ["User-Agent": "Bhromondishari/\(version) (com.bhromondishari.app; iOS)"]
        session.requestCachePolicy = .useProtocolCachePolicy
        MLNNetworkConfiguration.sharedManager.sessionConfiguration = session
    }

    var body: some Scene {
        WindowGroup {
            ComposeContent()
                .ignoresSafeArea()
        }
    }
}

private struct ComposeContent: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        do {
            let directory = try localDatabaseDirectory()
            let bridge = NativeBridge()
            let controller = MainViewControllerKt.MainViewController(
                nativeBridge: bridge,
                databaseDirectory: directory.path
            )
            bridge.presenter = controller
            return controller
        } catch {
            return UIHostingController(rootView: Text("Unable to open local profile storage.").padding())
        }
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}

    private func localDatabaseDirectory() throws -> URL {
        let manager = FileManager.default
        let support = try manager.url(
            for: .applicationSupportDirectory,
            in: .userDomainMask,
            appropriateFor: nil,
            create: true
        )
        var directory = support.appendingPathComponent("Profiles", isDirectory: true)
        try manager.createDirectory(at: directory, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try directory.setResourceValues(values)
        return directory
    }
}
