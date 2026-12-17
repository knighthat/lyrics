import SwiftUI
import LyricsExample

// A screen for an iOS, macOS, tvOS or watchOS app.
struct ContentView: View {

    private let demo = LyricsDemo()

    @State private var title = "Never Gonna Give You Up"
    @State private var artist = "Rick Astley"
    @State private var result = ""

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                TextField("Title", text: $title)
                TextField("Artist", text: $artist)
                Button("Find lyrics") {
                    result = "Looking..."
                    demo.find(title: title, artist: artist) { result = $0 }
                }
                Text(result)
            }
            .padding()
        }
    }
}
