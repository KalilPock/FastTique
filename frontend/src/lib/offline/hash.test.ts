import { describe, expect, it } from 'vitest';
import { sha256Hex, toHex } from './hash';

describe('offline hash', () => {
  it('produces stable hex for a known value', async () => {
    expect(await sha256Hex('abc')).toBe(
      'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad',
    );
  });

  it('encodes bytes as lowercase hex', () => {
    expect(toHex(new Uint8Array([0, 15, 16, 255]))).toBe('000f10ff');
  });
});
