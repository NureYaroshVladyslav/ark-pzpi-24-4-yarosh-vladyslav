import type { Nutrients } from '../../core/types/common';
import { ENDPOINTS } from '../../core/api/endpoints';
import { getJSON } from '../../core/api/httpClient';

/** Read-only aggregations produced by FastAPI from the saved diary entries. */
export type DailySummary = {
  date: string;
  entry_count: number;
  meal_count: number;
  totals: Nutrients;
};

export type HistorySummary = {
  start_date: string;
  end_date: string;
  entry_count: number;
  active_days: number;
  totals: Nutrients;
  days: DailySummary[];
};

export const analyticsRepository = {
  dailyRemote(date: string): Promise<DailySummary> {
    return getJSON<DailySummary>(`${ENDPOINTS.analytics}/daily?date=${encodeURIComponent(date)}`);
  },
  historyRemote(startDate: string, endDate: string): Promise<HistorySummary> {
    const params = new URLSearchParams({ start_date: startDate, end_date: endDate });
    return getJSON<HistorySummary>(`${ENDPOINTS.analytics}/history?${params}`);
  },
};
