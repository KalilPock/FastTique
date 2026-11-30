/**
 * Money helpers. The API always speaks integer cents; this module only handles
 * presentation and user input.
 */
const brlFormatter = new Intl.NumberFormat('pt-BR', {
  style: 'currency',
  currency: 'BRL',
});

export function formatBRL(cents: number): string {
  return brlFormatter.format(cents / 100);
}

export function centsToDecimal(cents: number): number {
  return Number((cents / 100).toFixed(2));
}

export function decimalToCents(value: number): number {
  return Math.round(value * 100);
}

export function parseBRLToCents(input: string): number {
  const cleaned = input.replace(/[^\d,.-]/g, '').replace(/\./g, '').replace(',', '.');
  const parsed = Number.parseFloat(cleaned);
  return Number.isFinite(parsed) ? decimalToCents(parsed) : 0;
}
