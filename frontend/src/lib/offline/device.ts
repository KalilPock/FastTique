const DEVICE_STORAGE_KEY = 'fasttique.deviceId';

function generateDeviceId(): string {
  const random =
    typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID().slice(0, 8)
      : Math.random().toString(36).slice(2, 10);
  return `portaria-${random}`;
}

/**
 * Stable device identity for offline idempotency/P1.11. The same PWA install
 * keeps the same id across reloads so retries never look like new devices.
 */
export function getOrCreateDeviceId(): string {
  if (typeof window === 'undefined') {
    return generateDeviceId();
  }
  try {
    const stored = window.localStorage.getItem(DEVICE_STORAGE_KEY);
    if (stored && stored.trim()) {
      return stored;
    }
    const created = generateDeviceId();
    window.localStorage.setItem(DEVICE_STORAGE_KEY, created);
    return created;
  } catch {
    return generateDeviceId();
  }
}

export { DEVICE_STORAGE_KEY };
