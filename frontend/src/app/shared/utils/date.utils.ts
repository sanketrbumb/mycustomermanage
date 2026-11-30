/**
 * Formats a Date in the user's local timezone as YYYY-MM-DD.
 * Avoids the UTC off-by-one-day bug caused by Date.toISOString().slice(0, 10)
 * late in the evening in negative-UTC-offset timezones.
 */
export function localDateStr(date: Date = new Date()): string {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

/**
 * Formats a Date in the user's local timezone as YYYY-MM.
 */
export function localMonthStr(date: Date = new Date()): string {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  return `${year}-${month}`;
}

/**
 * Parses a YYYY-MM-DD date string in the user's local timezone.
 * Avoids JS `new Date("YYYY-MM-DD")` treating the string as UTC midnight,
 * which shifts the date backward by one day in negative-UTC-offset timezones.
 */
export function parseLocalDate(dateStr: string): Date {
  const [y, m, d] = dateStr.split("-").map(Number);
  return new Date(y, (m || 1) - 1, d || 1);
}
