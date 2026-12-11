import { sleep } from 'k6';

export const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8081/api/v1').replace(/\/+$/, '');
export const EVENT_SLUG = __ENV.EVENT_SLUG || 'favo-sonoro';
export const QUANTITY = Number(__ENV.QUANTITY || 1);
export const SLEEP_SECONDS = Number(__ENV.SLEEP || 0.5);

/** RFC 4122 v4-ish UUID built from Math.random; unique enough for load ids. */
export function uniqueId() {
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (character) => {
    const random = Math.floor(Math.random() * 16);
    const value = character === 'x' ? random : (random & 0x3) | 0x8;
    return value.toString(16);
  });
}

/** Valid CPF with check digits, derived from a numeric seed. */
export function cpf(seed) {
  const base = String((seed * 2654435761) % 1000000000).padStart(9, '0');

  function checkDigit(digits, length) {
    let sum = 0;
    for (let index = 0; index < length; index++) {
      sum += Number(digits[index]) * (length + 1 - index);
    }
    const remainder = (sum * 10) % 11;
    return remainder === 10 ? 0 : remainder;
  }

  const first = checkDigit(base, 9);
  const second = checkDigit(`${base}${first}`, 10);
  const value = `${base}${first}${second}`;
  return /^(\d)\1{10}$/.test(value) ? '52998224725' : value;
}

export function buyer(seed) {
  return {
    name: 'Carga FastTique',
    email: `load+${uniqueId()}@fasttique.test`,
    cpf: cpf(seed),
  };
}

/**
 * Locally the backend is hit directly, so a per-iteration X-Forwarded-For keeps
 * the 10 orders/min per-IP limiter out of the way. Behind Caddy the header is
 * rewritten and the limiter applies to the real client IP.
 */
export function headers(extra = {}) {
  return {
    'Content-Type': 'application/json',
    'X-Forwarded-For': `198.18.${__VU % 250}.${(__ITER + 1) % 250}`,
    ...extra,
  };
}

export function pace() {
  sleep(SLEEP_SECONDS);
}
