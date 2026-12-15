import CoreBluetooth
import SwiftUI

@MainActor
final class Peripheral: NSObject, ObservableObject, CBPeripheralManagerDelegate {
    private static let serviceID = CBUUID(string: "D6897F21-C8F6-47CE-94DB-C586C72F1E47")
    private static let requestID = CBUUID(string: "D6897F22-C8F6-47CE-94DB-C586C72F1E47")
    private static let responseID = CBUUID(string: "D6897F23-C8F6-47CE-94DB-C586C72F1E47")
    private static let trustKey = "approvedWatch"
    @Published private(set) var status = "Starting Bluetooth…"
    @Published private(set) var pending: UUID?
    @Published private(set) var approved = UserDefaults.standard.string(forKey: Peripheral.trustKey)
    private var manager: CBPeripheralManager!
    private var response: CBMutableCharacteristic?
    private var subscriber: CBCentral?
    private var incoming = Frames()
    private var outgoing: ArraySlice<Data> = []
    private var job: Task<Void, Never>?
    private let music = MusicBridge()

    override init() {
        super.init()
        manager = CBPeripheralManager(delegate: self, queue: .main, options: [
            CBPeripheralManagerOptionRestoreIdentifierKey: "dev.wristtune.peripheral.v1"
        ])
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, willRestoreState dict: [String: Any]) {
        let services = dict[CBPeripheralManagerRestoredStateServicesKey] as? [CBMutableService]
        let service = services?.first { $0.uuid == Self.serviceID }
        response = service?.characteristics?.first { $0.uuid == Self.responseID } as? CBMutableCharacteristic
        for central in response?.subscribedCentrals ?? [] { subscribed(central) }
    }

    func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
        guard peripheral.state == .poweredOn else {
            status = peripheral.state == .unauthorized ? "Allow Bluetooth in Settings" : "Bluetooth unavailable"
            clearConnection()
            response = nil
            return
        }
        if response != nil {
            advertise(peripheral)
            return
        }
        let service = CBMutableService(type: Self.serviceID, primary: true)
        let input = CBMutableCharacteristic(type: Self.requestID, properties: [.write],
            value: nil, permissions: [.writeable, .writeEncryptionRequired])
        let output = CBMutableCharacteristic(type: Self.responseID,
            properties: [.notify, .notifyEncryptionRequired], value: nil, permissions: [])
        service.characteristics = [input, output]
        response = output
        peripheral.add(service)
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, didAdd service: CBService, error: Error?) {
        if let error {
            status = error.localizedDescription
            response = nil
        } else {
            advertise(peripheral)
        }
    }

    private func advertise(_ peripheral: CBPeripheralManager) {
        if !peripheral.isAdvertising {
            peripheral.startAdvertising([
                CBAdvertisementDataServiceUUIDsKey: [Self.serviceID],
                CBAdvertisementDataLocalNameKey: "WristTune"
            ])
        }
        if subscriber == nil { status = "Ready for watch" }
    }

    func peripheralManagerDidStartAdvertising(_ peripheral: CBPeripheralManager, error: Error?) {
        if let error { status = error.localizedDescription }
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral,
                           didSubscribeTo characteristic: CBCharacteristic) {
        if characteristic.uuid == Self.responseID { subscribed(central) }
    }

    private func subscribed(_ central: CBCentral) {
        if central.identifier.uuidString == approved {
            subscriber = central
            pending = nil
            status = "Watch connected"
        } else if approved == nil && pending == nil {
            pending = central.identifier
        }
    }

    func approve(_ displayed: UUID) {
        guard approved == nil, pending == displayed,
              let central = response?.subscribedCentrals?.first(where: {
            $0.identifier == displayed
        }) else { return }
        approved = displayed.uuidString
        UserDefaults.standard.set(approved, forKey: Self.trustKey)
        subscribed(central)
    }

    func forget() {
        approved = nil
        UserDefaults.standard.removeObject(forKey: Self.trustKey)
        clearConnection()
        status = "Reconnect the watch to approve it"
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral,
                           didUnsubscribeFrom characteristic: CBCharacteristic) {
        if central.identifier == pending { pending = nil }
        if central.identifier == subscriber?.identifier {
            clearConnection()
            status = "Ready for watch"
        }
    }

    private func clearConnection() {
        job?.cancel()
        job = nil
        pending = nil
        subscriber = nil
        incoming = Frames()
        outgoing.removeAll()
        music.resetSearch()
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, didReceiveWrite requests: [CBATTRequest]) {
        guard let first = requests.first else { return }
        // CoreBluetooth requires one response to the first request for the batch.
        guard let central = subscriber, central.identifier.uuidString == approved, requests.allSatisfy({
            $0.central.identifier == central.identifier && $0.characteristic.uuid == Self.requestID
        }) else {
            peripheral.respond(to: first, withResult: .insufficientAuthorization)
            return
        }
        do {
            var complete: Data?
            for request in requests {
                guard request.offset == 0, let packet = request.value, complete == nil else {
                    throw Frames.Failure.invalid
                }
                complete = try incoming.accept(packet)
            }
            if let complete {
                let message = try Request.decode(complete)
                // A new full request supersedes an abandoned response after timeout.
                job?.cancel()
                outgoing.removeAll()
                job = Task { [weak self] in
                    guard let self, !Task.isCancelled else { return }
                    let reply = await self.music.perform(message)
                    guard !Task.isCancelled else { return }
                    self.send(reply, to: central)
                }
            }
            peripheral.respond(to: first, withResult: .success)
        } catch {
            incoming = Frames()
            peripheral.respond(to: first, withResult: .invalidAttributeValueLength)
        }
    }

    private func send(_ reply: Reply, to central: CBCentral) {
        do {
            let encoder = JSONEncoder()
            var data = try encoder.encode(reply)
            if data.count > Frames.limit {
                data = try encoder.encode(Reply.failure(reply.id, "Reply too large. Narrow your search."))
            }
            outgoing = Frames.encode(data, maxValue: central.maximumUpdateValueLength)[...]
            flush()
        } catch {
            status = error.localizedDescription
        }
    }

    private func flush() {
        guard let subscriber, let response else { return }
        while let packet = outgoing.first {
            // false means the Bluetooth transmit queue is full. Retain this
            // very packet until the delegate says there's room again.
            guard manager.updateValue(packet, for: response, onSubscribedCentrals: [subscriber]) else {
                return
            }
            outgoing.removeFirst()
        }
    }

    func peripheralManagerIsReady(toUpdateSubscribers peripheral: CBPeripheralManager) { flush() }
}
