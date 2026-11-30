import CommonCrypto
import ComposeApp
import PhotosUI
import Security
import UIKit
import UniformTypeIdentifiers

final class NativeBridge: NSObject, IosNativeBridge, PHPickerViewControllerDelegate {
    weak var presenter: UIViewController?
    private var photoCallback: IosPhotoCallback?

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
        landmarks: [Landmark],
        selectedId: KotlinLong?,
        draftPoint: Coordinates?,
        picking: Bool,
        camera: MapCamera
    ) {
        (view as? LandmarkMapView)?.update(
            landmarks: landmarks,
            selectedId: selectedId?.int64Value,
            draftPoint: draftPoint,
            picking: picking,
            camera: camera
        )
    }

    func releaseMap(view: UIView) {
        (view as? LandmarkMapView)?.tearDown()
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
