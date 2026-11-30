/**
 * SHA-256 hex of a raw QR token (WebCrypto). The snapshot only stores hashes,
 * so the PWA hashes the scanned value before matching it locally.
 */
export async function sha256Hex(value: string): Promise<string> {
  const cryptoApi = globalThis.crypto;
  if (!cryptoApi?.subtle) {
    throw new Error('WebCrypto indisponível neste dispositivo.');
  }
  const data = new TextEncoder().encode(value);
  const digest = await cryptoApi.subtle.digest('SHA-256', data);
  return toHex(new Uint8Array(digest));
}

export function toHex(bytes: Uint8Array): string {
  let hex = '';
  for (const byte of bytes) {
    hex += byte.toString(16).padStart(2, '0');
  }
  return hex;
}
