import AVFoundation
import SwiftUI
import UIKit

@main
struct PlysApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @State private var model = AppModel(api: PlysApi(store: KeychainSessionStore()))

    init() {
        // Videos play with the silent switch on, and on AirPlay devices while the phone is locked.
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback, policy: .longFormVideo)
        let navigation = UINavigationBarAppearance()
        navigation.configureWithOpaqueBackground()
        navigation.backgroundColor = UIColor(Plys.surface950)
        navigation.shadowColor = .clear
        navigation.titleTextAttributes = [.foregroundColor: UIColor(Plys.textStrong)]
        UINavigationBar.appearance().standardAppearance = navigation
        UINavigationBar.appearance().compactAppearance = navigation
        let tabs = UITabBarAppearance()
        tabs.configureWithOpaqueBackground()
        tabs.backgroundColor = UIColor(Plys.surface900)
        UITabBar.appearance().standardAppearance = tabs
        UITabBar.appearance().scrollEdgeAppearance = tabs
        UITabBar.appearance().unselectedItemTintColor = UIColor(Plys.muted)
    }

    var body: some Scene {
        WindowGroup {
            RootView().environment(model)
        }
    }
}

/// The app stays upright on a phone for now; the player rotates freely. Tablets always follow the device, the layouts
/// adapting to their width.
enum Orientation {
    @MainActor static var landscapeAllowed = false

    @MainActor static var supported: UIInterfaceOrientationMask {
        if UIDevice.current.userInterfaceIdiom == .pad || landscapeAllowed { return .allButUpsideDown }
        return .portrait
    }

    @MainActor static func allowLandscape(_ allowed: Bool) {
        landscapeAllowed = allowed
        for scene in UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }) {
            scene.windows.first?.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
            if !allowed && UIDevice.current.userInterfaceIdiom == .phone {
                scene.requestGeometryUpdate(.iOS(interfaceOrientations: .portrait))
            }
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        MainActor.assumeIsolated { Orientation.supported }
    }
}
