import { describe, expect, it } from 'vitest';
import { createScanGate } from './scanGate';

function gateWithClock() {
  let timestamp = 1000;
  const gate = createScanGate({ cooldownMs: 2000, now: () => timestamp });
  return {
    gate,
    advance(ms: number) {
      timestamp += ms;
    },
  };
}

describe('createScanGate', () => {
  it('accepts a value once and ignores the same value during the cooldown', () => {
    const { gate } = gateWithClock();

    expect(gate.accept('qr-1')).toBe(true);
    expect(gate.accept('qr-1')).toBe(false);
  });

  it('accepts the same value again after the cooldown elapses', () => {
    const { gate, advance } = gateWithClock();

    expect(gate.accept('qr-1')).toBe(true);
    advance(1999);
    expect(gate.accept('qr-1')).toBe(false);
    advance(1);
    expect(gate.accept('qr-1')).toBe(true);
  });

  it('accepts different values back to back', () => {
    const { gate } = gateWithClock();

    expect(gate.accept('qr-1')).toBe(true);
    expect(gate.accept('qr-2')).toBe(true);
  });

  it('ignores blank values', () => {
    const { gate } = gateWithClock();

    expect(gate.accept('   ')).toBe(false);
  });
});
