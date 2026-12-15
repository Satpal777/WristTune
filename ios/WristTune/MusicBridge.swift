import Foundation
import MusicKit

struct Request: Decodable {
    let id: String
    let op: String
    let q: String?
    let source: String?
    let song: String?

    static func decode(_ data: Data) throws -> Request {
        // v1 requests contain only string fields. Reject nesting before JSONDecoder.
        guard data.count <= 2048, data.first == 0x7B, !data.contains(0),
              String(data: data, encoding: .utf8) != nil else { throw Frames.Failure.invalid }
        var quoted = false
        var escaped = false
        for byte in data.dropFirst() {
            if escaped { escaped = false }
            else if quoted && byte == 0x5C { escaped = true }
            else if byte == 0x22 { quoted.toggle() }
            else if !quoted && (byte == 0x7B || byte == 0x5B) { throw Frames.Failure.invalid }
        }
        let request = try JSONDecoder().decode(Request.self, from: data)
        guard UUID(uuidString: request.id) != nil, request.op.utf16.count <= 16,
              (request.q?.utf16.count ?? 0) <= 100, (request.source?.utf16.count ?? 0) <= 16,
              (request.song?.utf16.count ?? 0) <= 256 else { throw Frames.Failure.invalid }
        return request
    }
}

struct Item: Encodable {
    let id: String
    let title: String
    let artist: String
}

struct Reply: Encodable {
    let id: String
    var ok = true
    var items: [Item]?
    var error: String?

    static func failure(_ id: String, _ message: String) -> Reply {
        Reply(id: id, ok: false, error: String(message.prefix(180)))
    }
}

@MainActor
final class MusicBridge {
    // SystemMusicPlayer.queue exposes currentEntry, but only the application
    // player's queue exposes entries. Keep playback and Up Next on one player.
    private let player = ApplicationMusicPlayer.shared
    private var matches: [String: Song] = [:]

    func resetSearch() { matches.removeAll() }

    func perform(_ request: Request) async -> Reply {
        let id = request.id
        guard MusicAuthorization.currentStatus == .authorized else {
            return .failure(id, "Allow Apple Music access in WristTune Companion.")
        }
        do {
            switch request.op {
            case "queue":
                let queue = player.queue
                let entries = Array(queue.entries)
                let current = entries.firstIndex { $0.id == queue.currentEntry?.id }
                let future = entries.dropFirst(current.map { $0 + 1 } ?? 0)
                return Reply(id: id, items: future.prefix(20).map {
                    Item(id: $0.id, title: $0.title, artist: $0.subtitle ?? "")
                })
            case "search":
                guard let term = request.q, !term.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
                    return .failure(id, "Enter a song or artist.")
                }
                let songs: [Song]
                switch request.source {
                case "library":
                    var search = MusicLibrarySearchRequest(term: term, types: [Song.self])
                    search.limit = 10
                    let response = try await search.response()
                    songs = Array(response.songs)
                case "catalog":
                    var search = MusicCatalogSearchRequest(term: term, types: [Song.self])
                    search.limit = 10
                    let response = try await search.response()
                    songs = Array(response.songs)
                default:
                    return .failure(id, "Unknown search source.")
                }
                try Task.checkCancellation()
                // Library and catalog IDs can overlap. Return opaque, short-lived
                // handles and play the exact Song objects returned by MusicKit.
                matches.removeAll()
                let items = songs.prefix(10).map { song -> Item in
                    let key = UUID().uuidString
                    matches[key] = song
                    return Item(id: key, title: song.title, artist: song.artistName)
                }
                return Reply(id: id, items: items)
            case "play", "next":
                guard let key = request.song, let song = matches[key] else {
                    return .failure(id, "Result expired. Search again.")
                }
                if request.op == "play" {
                    player.queue = [song]
                    try await player.play()
                } else if player.queue.entries.isEmpty {
                    player.queue = [song]
                } else {
                    try await player.queue.insert(song, position: .afterCurrentEntry)
                }
                return Reply(id: id)
            default:
                return .failure(id, "Unknown operation.")
            }
        } catch {
            return .failure(id, error.localizedDescription)
        }
    }
}
