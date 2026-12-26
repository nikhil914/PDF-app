import PdfApp
import SwiftUI

@main
struct PDFApp: App {
    private let app = IosApp()

    var body: some Scene {
        WindowGroup {
            Reader(controller: app.controller)
                .ignoresSafeArea()
                .onOpenURL { app.open(url: $0) }
        }
    }
}

private struct Reader: UIViewControllerRepresentable {
    let controller: UIViewController

    func makeUIViewController(context: Context) -> UIViewController { controller }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
