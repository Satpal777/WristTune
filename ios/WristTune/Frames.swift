import Foundation

// See protocol/Frames.kt. ATT preserves individual packet boundaries, not
// message boundaries. UTF-8 scalars can straddle two packets.
struct Frames {
    static let limit = 16 * 1024
    private var expected = 0
    private var bytes = Data()
    enum Failure: Error { case invalid }

    mutating func accept(_ packet: Data) throws -> Data? {
        guard (3...512).contains(packet.count) else { throw Failure.invalid }
        let low = Int(packet[packet.startIndex])
        let high = Int(packet[packet.startIndex + 1])
        let sequence = low | ((high & 127) << 8)
        if sequence == 0 { self = Frames() }
        guard sequence == expected, bytes.count + packet.count - 2 <= Self.limit else {
            throw Failure.invalid
        }
        bytes.append(packet.dropFirst(2))
        expected += 1
        guard high & 128 != 0 else { return nil }
        let complete = bytes
        self = Frames()
        return complete
    }

    static func encode(_ bytes: Data, maxValue: Int) -> [Data] {
        let size = min(maxValue, 512) - 2
        guard size > 0, (1...limit).contains(bytes.count) else { return [] }
        return stride(from: 0, to: bytes.count, by: size).map { offset in
            let end = min(bytes.count, offset + size)
            let header = (offset / size) | (end == bytes.count ? 0x8000 : 0)
            var packet = Data([UInt8(header & 255), UInt8(header >> 8)])
            packet.append(bytes[offset..<end])
            return packet
        }
    }
}
