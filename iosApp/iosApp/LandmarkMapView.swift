import ComposeApp
import CoreLocation
import MapLibre
import UIKit

final class LandmarkMapView: UIView, MLNMapViewDelegate {
    private static let basemapId = "osm"
    private static let landmarkLayerId = "landmarks"
    private static let selectedLayerId = "selected-landmark"
    private static let draftLayerId = "draft-landmark"
    private static let styleJSON = """
    {
      "version": 8,
      "sources": {
        "osm": {
          "type": "raster",
          "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
          "tileSize": 256,
          "maxzoom": 19,
          "attribution": "<a href='https://www.openstreetmap.org/copyright'>© OpenStreetMap contributors</a>"
        }
      },
      "layers": [
        {"id":"ground","type":"background","paint":{"background-color":"#e6ece8"}},
        {"id":"osm","type":"raster","source":"osm"}
      ]
    }
    """

    private let mapView: MLNMapView
    private var callbacks: IosMapCallbacks?
    private var markerSource: MLNShapeSource?
    private var markers: [Marker] = []
    private var picking = false
    private var camera: CameraPosition?
    private var applyingCamera = false
    private var reportedTileError = false
    private var failedTiles = Set<String>()

    init(callbacks: IosMapCallbacks) {
        self.callbacks = callbacks
        mapView = MLNMapView(frame: .zero, styleJSON: Self.styleJSON)
        super.init(frame: .zero)

        mapView.prefetchesTiles = false
        mapView.tileCacheEnabled = true
        mapView.showsUserLocation = false
        mapView.showsAttributionButton = false
        mapView.showsLogoView = false
        mapView.isPitchEnabled = false
        mapView.isRotateEnabled = false
        mapView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        mapView.frame = bounds
        addSubview(mapView)
        mapView.delegate = self
        if let style = mapView.style {
            installMarkerLayers(in: style)
        }

        let tap = UITapGestureRecognizer(target: self, action: #selector(handleTap(_:)))
        for case let recognizer as UITapGestureRecognizer in mapView.gestureRecognizers ?? []
            where recognizer.numberOfTapsRequired > 1 {
            tap.require(toFail: recognizer)
        }
        tap.cancelsTouchesInView = false
        mapView.addGestureRecognizer(tap)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("Use init(callbacks:)") }

    func update(
        landmarks: [Landmark],
        selectedId: Int64?,
        draftPoint: Coordinates?,
        picking: Bool,
        camera: MapCamera
    ) {
        self.picking = picking
        let position = CameraPosition(
            latitude: camera.center.latitude,
            longitude: camera.center.longitude,
            zoom: camera.zoom
        )
        if self.camera != position {
            self.camera = position
            applyingCamera = true
            mapView.setCenter(position.coordinate, zoomLevel: position.zoom, animated: false)
            applyingCamera = false
        }

        var next = landmarks.map { landmark in
            Marker(
                id: String(landmark.id),
                latitude: landmark.coordinates.latitude,
                longitude: landmark.coordinates.longitude,
                kind: landmark.id == selectedId ? "selected" : "landmark"
            )
        }
        if let draftPoint {
            next.append(Marker(
                id: "draft",
                latitude: draftPoint.latitude,
                longitude: draftPoint.longitude,
                kind: "draft"
            ))
        }
        if next != markers {
            markers = next
            drawMarkers()
        }
    }

    func tearDown() {
        mapView.delegate = nil
        callbacks = nil
        markerSource = nil
    }

    @objc private func handleTap(_ recognizer: UITapGestureRecognizer) {
        let point = recognizer.location(in: mapView)
        if picking {
            let coordinate = mapView.convert(point, toCoordinateFrom: mapView)
            if CLLocationCoordinate2DIsValid(coordinate) {
                callbacks?.pointSelected(latitude: coordinate.latitude, longitude: coordinate.longitude)
            }
            return
        }

        let touchRect = CGRect(x: point.x - 12, y: point.y - 12, width: 24, height: 24)
        let hits = mapView.visibleFeatures(
            in: touchRect,
            styleLayerIdentifiers: [Self.selectedLayerId, Self.landmarkLayerId]
        )
        if let hit = hits.first, let value = hit.attribute(forKey: "landmarkId") as? String,
           let id = Int64(value) {
            callbacks?.markerSelected(id: id)
        }
    }

    func mapView(_ mapView: MLNMapView, didFinishLoading style: MLNStyle) {
        installMarkerLayers(in: style)
    }

    private func installMarkerLayers(in style: MLNStyle) {
        let identifier = "course-landmarks"
        guard style.source(withIdentifier: identifier) == nil else { return }
        let source = MLNShapeSource(identifier: identifier, shape: nil, options: nil)
        style.addSource(source)
        markerSource = source

        addLayer(Self.landmarkLayerId, kind: "landmark", color: .systemTeal,
                 radius: 7, source: source, style: style)
        addLayer(Self.selectedLayerId, kind: "selected", color: .systemBlue,
                 radius: 10, source: source, style: style)
        addLayer(Self.draftLayerId, kind: "draft", color: .systemOrange,
                 radius: 10, source: source, style: style)
        drawMarkers()
    }

    func mapView(_ mapView: MLNMapView, regionDidChangeAnimated animated: Bool) {
        guard !applyingCamera, camera != nil else { return }
        let center = mapView.centerCoordinate
        guard CLLocationCoordinate2DIsValid(center) else { return }
        let position = CameraPosition(latitude: center.latitude, longitude: center.longitude, zoom: mapView.zoomLevel)
        if camera != position {
            camera = position
            callbacks?.cameraChanged(latitude: position.latitude, longitude: position.longitude, zoom: position.zoom)
        }
    }

    func mapViewDidFailLoadingMap(_ mapView: MLNMapView, withError error: Error) {
        reportTileError(true)
    }

    func mapViewDidBecomeIdle(_ mapView: MLNMapView) {
        reportTileError(!failedTiles.isEmpty)
    }

    @objc(mapView:tileDidTriggerAction:x:y:z:wrap:overscaledZ:sourceID:)
    func mapView(
        _ mapView: MLNMapView,
        tileDidTriggerAction operation: MLNTileOperation,
        x: Int,
        y: Int,
        z: Int,
        wrap: Int,
        overscaledZ: Int,
        sourceID: String
    ) {
        guard sourceID == Self.basemapId else { return }
        let tileId = "\(z)/\(x)/\(y)/\(wrap)"
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            switch operation {
            case .error:
                self.failedTiles.insert(tileId)
            case .endParse, .cancelled:
                self.failedTiles.remove(tileId)
            default:
                return
            }
            self.reportTileError(!self.failedTiles.isEmpty)
        }
    }

    private func reportTileError(_ failed: Bool) {
        if reportedTileError != failed {
            reportedTileError = failed
            callbacks?.tileErrorChanged(failed: failed)
        }
    }

    private func drawMarkers() {
        guard let markerSource else { return }
        let features = markers.map { marker in
            let feature = MLNPointFeature()
            feature.coordinate = CLLocationCoordinate2D(latitude: marker.latitude, longitude: marker.longitude)
            feature.identifier = marker.id as NSString
            feature.attributes = ["landmarkId": marker.id, "kind": marker.kind]
            return feature
        }
        markerSource.shape = MLNShapeCollectionFeature(shapes: features)
    }

    private func addLayer(
        _ identifier: String,
        kind: String,
        color: UIColor,
        radius: Double,
        source: MLNShapeSource,
        style: MLNStyle
    ) {
        let layer = MLNCircleStyleLayer(identifier: identifier, source: source)
        layer.predicate = NSPredicate(format: "kind == %@", kind)
        layer.circleColor = NSExpression(forConstantValue: color)
        layer.circleRadius = NSExpression(forConstantValue: radius)
        layer.circleStrokeColor = NSExpression(forConstantValue: UIColor.white)
        layer.circleStrokeWidth = NSExpression(forConstantValue: 2)
        style.addLayer(layer)
    }

    private struct Marker: Equatable {
        var id: String
        var latitude: Double
        var longitude: Double
        var kind: String
    }

    private struct CameraPosition: Equatable {
        var latitude: Double
        var longitude: Double
        var zoom: Double
        var coordinate: CLLocationCoordinate2D {
            CLLocationCoordinate2D(latitude: latitude, longitude: longitude)
        }
    }
}
