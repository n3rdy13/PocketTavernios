import Shared
import SwiftUI

/// The whole app is written in Kotlin (see ../shared). This only puts it on screen.
@main
struct PocketTavernApp: App {
    var body: some Scene {
        WindowGroup {
            KotlinApp().ignoresSafeArea()
        }
    }
}

private struct KotlinApp: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
