export interface ScanGateOptions {
  cooldownMs?: number;
  now?: () => number;
}

export interface ScanGate {
  accept(value: string): boolean;
  reset(): void;
}

/**
 * Guards the manual and camera scanners against duplicate frames: the same
 * value is ignored for {@link cooldownMs} after being accepted (P1.13).
 */
export function createScanGate(options: ScanGateOptions = {}): ScanGate {
  const cooldownMs = options.cooldownMs ?? 2000;
  const now = options.now ?? (() => Date.now());
  let lastValue: string | null = null;
  let lastAt = 0;

  return {
    accept(value: string): boolean {
      const normalized = value.trim();
      if (!normalized) {
        return false;
      }
      const timestamp = now();
      if (normalized === lastValue && timestamp - lastAt < cooldownMs) {
        return false;
      }
      lastValue = normalized;
      lastAt = timestamp;
      return true;
    },
    reset(): void {
      lastValue = null;
      lastAt = 0;
    },
  };
}
