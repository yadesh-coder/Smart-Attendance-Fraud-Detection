import React, { useEffect, useRef } from 'react';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';
import { CheckCircle2, MapPin } from 'lucide-react';
import { Button } from '../common/Button';

// Default campus-neutral view (India center) only when no prior GPS seed is available
const DEFAULT_CENTER = [13.0827, 80.2707];

/**
 * Faculty-only Leaflet map picker using free OpenStreetMap tiles (no API key, no credit card).
 * Shows draggable classroom marker + configured attendance radius circle.
 * Requires explicit confirmation before accepting manual coordinates.
 */
export const ClassroomLocationPicker = ({
  initialCenter,
  radiusMeters = 100,
  selectedPosition,
  isConfirmed = false,
  onSelectPosition,
  onConfirm,
}) => {
  const mapContainerRef = useRef(null);
  const mapRef = useRef(null);
  const markerRef = useRef(null);
  const circleRef = useRef(null);

  const startCenter =
    selectedPosition
      ? [selectedPosition.latitude, selectedPosition.longitude]
      : initialCenter
      ? [initialCenter.latitude, initialCenter.longitude]
      : DEFAULT_CENTER;

  useEffect(() => {
    if (!mapContainerRef.current || mapRef.current) return;

    const map = L.map(mapContainerRef.current, {
      center: startCenter,
      zoom: selectedPosition || initialCenter ? 17 : 12,
      scrollWheelZoom: true,
    });

    // Free OpenStreetMap standard tiles with required attribution
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; OpenStreetMap contributors',
    }).addTo(map);

    const markerIcon = L.divIcon({
      className: 'sa-map-marker',
      html: '<div style="width:18px;height:18px;border-radius:9999px;background:#D4FF00;border:3px solid #0B0D0E;box-shadow:0 0 0 2px rgba(212,255,0,0.45);"></div>',
      iconSize: [18, 18],
      iconAnchor: [9, 9],
    });

    const marker = L.marker(startCenter, {
      draggable: true,
      icon: markerIcon,
    }).addTo(map);

    const circle = L.circle(startCenter, {
      radius: Number(radiusMeters) || 100,
      color: '#D4FF00',
      weight: 2,
      fillColor: '#D4FF00',
      fillOpacity: 0.12,
    }).addTo(map);

    const emitPosition = (latlng) => {
      const lat = Number(latlng.lat.toFixed(6));
      const lng = Number(latlng.lng.toFixed(6));
      circle.setLatLng([lat, lng]);
      onSelectPosition?.({ latitude: lat, longitude: lng });
    };

    marker.on('dragend', () => emitPosition(marker.getLatLng()));
    map.on('click', (e) => {
      marker.setLatLng(e.latlng);
      emitPosition(e.latlng);
    });

    // Seed initial position only if none selected yet
    if (!selectedPosition) {
      emitPosition({ lat: startCenter[0], lng: startCenter[1] });
    }

    mapRef.current = map;
    markerRef.current = marker;
    circleRef.current = circle;

    // Ensure tiles size correctly when container becomes visible
    setTimeout(() => map.invalidateSize(), 150);

    return () => {
      map.remove();
      mapRef.current = null;
      markerRef.current = null;
      circleRef.current = null;
    };
  }, []);

  // Keep radius circle synced with configured attendance radius
  useEffect(() => {
    if (circleRef.current) {
      circleRef.current.setRadius(Number(radiusMeters) || 100);
    }
  }, [radiusMeters]);

  return (
    <div className="space-y-3">
      <div className="rounded-xl overflow-hidden border border-[#2A2E33] bg-[#0B0D0E]">
        <div
          ref={mapContainerRef}
          className="w-full h-[280px] sm:h-[320px]"
          aria-label="Classroom location selection map"
        />
      </div>

      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 rounded-xl border border-[#272A2E] bg-[#111315] p-3">
        <div className="flex items-start gap-2.5 text-xs min-w-0">
          <MapPin className="w-4 h-4 text-[#D4FF00] shrink-0 mt-0.5" />
          <div className="space-y-0.5 min-w-0">
            <p className="font-medium text-[#F5F5F5]">
              {isConfirmed ? 'Manual classroom location confirmed' : 'Click map or drag marker to classroom'}
            </p>
            <p className="text-[11px] text-[#9CA3AF]">
              Source: <span className="text-[#E4E4E7] font-mono">MANUAL_MAP</span> · Radius:{' '}
              <span className="text-[#E4E4E7] tabular-nums">{Number(radiusMeters) || 100}m</span> (not a GPS accuracy reading)
            </p>
          </div>
        </div>

        <Button
          type="button"
          variant={isConfirmed ? 'secondary' : 'primary'}
          size="sm"
          icon={isConfirmed ? <CheckCircle2 className="w-3.5 h-3.5 text-[#4ADE80]" /> : <MapPin className="w-3.5 h-3.5" />}
          onClick={onConfirm}
          disabled={!selectedPosition}
          className="shrink-0"
        >
          {isConfirmed ? 'Location Confirmed' : 'Confirm Classroom Location'}
        </Button>
      </div>
    </div>
  );
};
