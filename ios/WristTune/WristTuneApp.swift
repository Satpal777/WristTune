import MusicKit
import SwiftUI
import UIKit

@main
@MainActor
struct WristTuneApp: App {
    // Create the manager on launch, including CoreBluetooth restoration launches.
    private let peripheral = Peripheral()

    var body: some Scene {
        WindowGroup { CompanionView(link: peripheral) }
    }
}

struct CompanionView: View {
    @ObservedObject var link: Peripheral
    @Environment(\.scenePhase) private var phase
    @State private var authorization = MusicAuthorization.currentStatus

    var body: some View {
        NavigationStack {
            List {
                Section("Apple Music") {
                    if authorization == .authorized {
                        Label("Music access enabled", systemImage: "checkmark.circle")
                    } else if authorization == .notDetermined {
                        Button("Allow Apple Music access") {
                            Task { authorization = await MusicAuthorization.request() }
                        }
                    } else {
                        Text("Allow Media & Apple Music in Settings.")
                        Button("Open settings") {
                            if let url = URL(string: UIApplication.openSettingsURLString) {
                                UIApplication.shared.open(url)
                            }
                        }
                    }
                    Text("Search on the watch. Play starts a new companion queue. Next inserts a song after the current track.")
                        .font(.footnote)
                }
                Section("Bluetooth") {
                    Label(link.status, systemImage: "applewatch")
                    if let pending = link.pending {
                        Text("A device subscribed (\(pending.uuidString.prefix(8))). Only approve if you just connected your watch.")
                        Button("Approve watch") { link.approve(pending) }
                    } else if link.approved != nil {
                        Button("Forget watch", role: .destructive) { link.forget() }
                    } else {
                        Text("On WristTune, scan nearby and select this iPhone. Confirm pairing on both devices.")
                    }
                }
            }
            .navigationTitle("WristTune")
        }
        .onChange(of: phase) { value in
            if value == .active { authorization = MusicAuthorization.currentStatus }
        }
    }
}
