/**
 * Central registry for active camera MediaStreams and geolocation watchPosition IDs.
 * Guarantees immediate cleanup on verification completion, cancellation, navigation,
 * session expiry, tab hide/close, unexpected errors, and logout — without ever
 * trying to revoke browser-level permissions or auto-reactivating sensors.
 */

const activeStreams = new Set();
const activeWatchIds = new Set();
const activeCleanupCallbacks = new Set();

export function stopMediaStream(stream, videoEl = null) {
  if (stream) {
    try {
      const tracks = typeof stream.getTracks === 'function' ? stream.getTracks() : [];
      tracks.forEach((track) => {
        try {
          track.stop();
        } catch {
          // ignore track stop error
        }
      });
    } catch {
      // ignore stream teardown error
    }
    activeStreams.delete(stream);
  }
  if (videoEl) {
    try {
      videoEl.pause?.();
      videoEl.srcObject = null;
    } catch {
      // ignore video element teardown error
    }
  }
}

export function registerMediaStream(stream) {
  if (stream) activeStreams.add(stream);
  return stream;
}

export function unregisterMediaStream(stream) {
  if (stream) activeStreams.delete(stream);
}

export function registerGeoWatch(watchId) {
  if (watchId !== null && watchId !== undefined) activeWatchIds.add(watchId);
  return watchId;
}

export function clearGeoWatch(watchId) {
  if (watchId !== null && watchId !== undefined) {
    activeWatchIds.delete(watchId);
    if (typeof navigator !== 'undefined' && navigator.geolocation) {
      try {
        navigator.geolocation.clearWatch(watchId);
      } catch {
        // ignore clearWatch error
      }
    }
  }
}

export function registerSensorCleanup(callback) {
  if (typeof callback === 'function') {
    activeCleanupCallbacks.add(callback);
  }
  return () => activeCleanupCallbacks.delete(callback);
}

export function releaseAllActiveSensors() {
  Array.from(activeCleanupCallbacks).forEach((cb) => {
    try {
      cb();
    } catch {
      // ignore callback error
    }
  });
  Array.from(activeStreams).forEach((stream) => stopMediaStream(stream));
  Array.from(activeWatchIds).forEach((id) => clearGeoWatch(id));
}
