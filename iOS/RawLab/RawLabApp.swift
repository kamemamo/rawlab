import SwiftUI

@main
struct RawLabApp: App {
    @State private var library = PhotoLibrary()

    var body: some Scene {
        WindowGroup {
            LibraryView()
                .environment(library)
                .preferredColorScheme(.dark)
                .tint(.orange)
        }
    }
}
