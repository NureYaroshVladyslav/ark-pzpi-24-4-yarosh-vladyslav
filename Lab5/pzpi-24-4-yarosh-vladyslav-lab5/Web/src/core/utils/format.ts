export function formatNumber(value: number, digits = 0): string { return value.toLocaleString('uk-UA', {maximumFractionDigits:digits}); }
