import CommonCrypto
import ComposeApp
import CoreLocation
import PhotosUI
import Security
import UIKit
import UniformTypeIdentifiers

final class NativeBridge: NSObject, IosNativeBridge, PHPickerViewControllerDelegate, CLLocationManagerDelegate {
    weak var presenter: UIViewController?
    private var photoCallback: IosPhotoCallback?
    private var locationCallback: IosLocationCallback?
    private var locationManager: CLLocationManager?
    private var locationTimeout: DispatchWorkItem?

    func normalizeUsername(username: String) -> String {
        username.precomposedStringWithCanonicalMapping
    }

    func randomSalt() -> Data? {
        var salt = Data(count: 16)
        let status = salt.withUnsafeMutableBytes { buffer in
            SecRandomCopyBytes(kSecRandomDefault, buffer.count, buffer.baseAddress!)
        }
        return status == errSecSuccess ? salt : nil
    }

    func newProfileId() -> String { UUID().uuidString }
    func currentTimeMillis() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    func passwordVerifier(password: String, salt: Data, iterations: Int32) -> Data? {
        guard salt.count == 16, iterations > 0 else { return nil }
        var verifier = Data(count: 32)
        let status = password.utf8CString.withUnsafeBufferPointer { passwordBytes in
            salt.withUnsafeBytes { saltBytes in
                verifier.withUnsafeMutableBytes { derivedBytes in
                    CCKeyDerivationPBKDF(
                        CCPBKDFAlgorithm(kCCPBKDF2),
                        passwordBytes.baseAddress,
                        passwordBytes.count - 1,
                        saltBytes.bindMemory(to: UInt8.self).baseAddress,
                        saltBytes.count,
                        CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256),
                        UInt32(iterations),
                        derivedBytes.bindMemory(to: UInt8.self).baseAddress,
                        derivedBytes.count
                    )
                }
            }
        }
        return status == Int32(kCCSuccess) ? verifier : nil
    }

    private func courseKeyQuery(profileId: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "com.bhromondishari.app.course",
            kSecAttrAccount as String: "course_key/\(profileId)",
            kSecAttrSynchronizable as String: false,
        ]
    }

    func loadCourseKey(profileId: String) -> String? {
        var query = courseKeyQuery(profileId: profileId)
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        query[kSecReturnData as String] = true
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess,
              let data = item as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func saveCourseKey(profileId: String, key: String) -> Bool {
        var query = courseKeyQuery(profileId: profileId)
        let data = Data(key.utf8)
        let value = [kSecValueData as String: data] as CFDictionary
        let status = SecItemUpdate(query as CFDictionary, value)
        if status == errSecSuccess { return true }
        guard status == errSecItemNotFound else { return false }
        query[kSecValueData as String] = data
        query[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        return SecItemAdd(query as CFDictionary, nil) == errSecSuccess
    }

    func removeCourseKey(profileId: String) -> Bool {
        let status = SecItemDelete(courseKeyQuery(profileId: profileId) as CFDictionary)
        return status == errSecSuccess || status == errSecItemNotFound
    }

    func createMap(callbacks: IosMapCallbacks) -> UIView {
        LandmarkMapView(callbacks: callbacks)
    }

    func updateMap(
        view: UIView,
        markers: [MapMarker],
        selectedId: KotlinLong?,
        draftPoint: Coordinates?,
        picking: Bool,
        camera: MapCamera
    ) {
        (view as? LandmarkMapView)?.update(
            markers: markers,
            selectedId: selectedId?.int64Value,
            draftPoint: draftPoint,
            picking: picking,
            camera: camera
        )
    }

    func releaseMap(view: UIView) {
        (view as? LandmarkMapView)?.tearDown()
    }

    func requestLocation(callback: IosLocationCallback) {
        cancelLocationRequest()
        let manager = CLLocationManager()
        locationManager = manager
        locationCallback = callback
        manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
        manager.delegate = self
        if manager.authorizationStatus == .notDetermined {
            manager.requestWhenInUseAuthorization()
        } else {
            locationManagerDidChangeAuthorization(manager)
        }
    }

    func cancelLocationRequest() {
        locationTimeout?.cancel()
        locationTimeout = nil
        locationManager?.delegate = nil
        locationManager?.stopUpdatingLocation()
        locationManager = nil
        locationCallback = nil
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard manager === locationManager else { return }
        switch manager.authorizationStatus {
        case .authorizedAlways, .authorizedWhenInUse:
            guard locationTimeout == nil else { return }
            let timeout = DispatchWorkItem { [weak self, weak manager] in
                guard let self, let manager else { return }
                self.finishLocation(manager: manager, coordinate: nil)
            }
            locationTimeout = timeout
            DispatchQueue.main.asyncAfter(deadline: .now() + 12, execute: timeout)
            manager.requestLocation()
        case .denied, .restricted:
            let callback = locationCallback
            cancelLocationRequest()
            callback?.denied()
        case .notDetermined:
            break
        @unknown default:
            finishLocation(manager: manager, coordinate: nil)
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        let point = locations.last(where: { $0.horizontalAccuracy >= 0 })?.coordinate
        finishLocation(manager: manager, coordinate: point)
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        finishLocation(manager: manager, coordinate: nil)
    }

    private func finishLocation(manager: CLLocationManager, coordinate: CLLocationCoordinate2D?) {
        guard manager === locationManager else { return }
        let callback = locationCallback
        cancelLocationRequest()
        if let coordinate, CLLocationCoordinate2DIsValid(coordinate) {
            callback?.found(latitude: coordinate.latitude, longitude: coordinate.longitude)
        } else {
            callback?.unavailable()
        }
    }

    func pickPhoto(callback: IosPhotoCallback) {
        guard let presenter, presenter.viewIfLoaded?.window != nil,
              presenter.presentedViewController == nil, photoCallback == nil else {
            callback.rejectUnreadable()
            return
        }
        var configuration = PHPickerConfiguration()
        configuration.filter = .images
        configuration.selectionLimit = 1
        configuration.preferredAssetRepresentationMode = .current
        let picker = PHPickerViewController(configuration: configuration)
        picker.delegate = self
        picker.isModalInPresentation = true
        photoCallback = callback
        presenter.present(picker, animated: true)
    }

    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        guard let callback = photoCallback else { return }
        photoCallback = nil
        guard let provider = results.first?.itemProvider else {
            callback.cancelled()
            return
        }

        guard let sourceIdentifier = provider.registeredTypeIdentifiers.first(where: {
            $0 != UTType.image.identifier && UTType($0)?.conforms(to: .image) == true
        }), let format = PhotoFormat(identifier: sourceIdentifier) else {
            callback.rejectUnsupported()
            return
        }

        let name = provider.suggestedName ?? "landmark"
        let stem = URL(fileURLWithPath: name).deletingPathExtension().lastPathComponent
        let fileName = "\(stem).\(format.fileExtension)"
        provider.loadFileRepresentation(forTypeIdentifier: sourceIdentifier) { url, error in
            guard error == nil, let url else {
                DispatchQueue.main.async { callback.rejectUnreadable() }
                return
            }
            do {
                let maxBytes = 2 * 1024 * 1024
                let file = try FileHandle(forReadingFrom: url)
                defer { try? file.close() }
                let data = try file.read(upToCount: maxBytes + 1) ?? Data()
                DispatchQueue.main.async {
                    if data.count > maxBytes {
                        callback.rejectTooLarge()
                    } else if data.isEmpty {
                        callback.rejectUnreadable()
                    } else {
                        callback.selected(fileName: fileName, mimeType: format.mimeType, data: data)
                    }
                }
            } catch {
                DispatchQueue.main.async { callback.rejectUnreadable() }
            }
        }
    }
}

private enum PhotoFormat: String {
    case jpeg = "public.jpeg"
    case png = "public.png"
    case webp = "org.webmproject.webp"

    init?(identifier: String) {
        self.init(rawValue: identifier)
    }

    var fileExtension: String { self == .jpeg ? "jpg" : String(describing: self) }
    var mimeType: String { "image/\(self)" }
}
