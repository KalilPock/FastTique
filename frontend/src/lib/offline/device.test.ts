import { afterEach, describe, expect, it, vi } from 'vitest';
import { DEVICE_STORAGE_KEY, getOrCreateDeviceId } from './device';

function fakeStorage() {
  const data = new Map<string, string>();
  return {
    getItem: (key: string) => data.get(key) ?? null,
    setItem: (key: string, value: string) => void data.set(key, value),
  };
}

describe('getOrCreateDeviceId', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('reuses the id persisted in localStorage across calls', () => {
    const storage = fakeStorage();
    vi.stubGlobal('window', { localStorage: storage });

    const first = getOrCreateDeviceId();
    const second = getOrCreateDeviceId();

    expect(first).toMatch(/^portaria-/);
    expect(second).toBe(first);
    expect(storage.getItem(DEVICE_STORAGE_KEY)).toBe(first);
  });

  it('keeps a previously stored id instead of generating a new one', () => {
    const storage = fakeStorage();
    storage.setItem(DEVICE_STORAGE_KEY, 'portaria-persisted');
    vi.stubGlobal('window', { localStorage: storage });

    expect(getOrCreateDeviceId()).toBe('portaria-persisted');
  });
});
