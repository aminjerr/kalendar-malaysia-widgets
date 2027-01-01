import { registerPlugin } from '@capacitor/core';

export type WidgetCategory =
  | 'federal' | 'state' | 'school' | 'islamic' | 'cultural' | 'personal';

export interface WidgetPrayerDay {
  date: string; // YYYY-MM-DD, Asia/Kuala_Lumpur
  imsak?: string; fajr: string; syuruk?: string; dhuha?: string;
  dhuhr: string; asr: string; maghrib: string; isha: string; // HH:MM 24h
  hijri?: string;
}

export type PlannerCategory = 'work' | 'personal' | 'ibadah';
export type PlannerPriority = 'high' | 'medium' | 'low';

export interface WidgetPlannerTask {
  id: string;
  title: string;
  category: PlannerCategory;
  priority: PlannerPriority;
  done: boolean;
}

export interface WidgetPlanner {
  date: string; // YYYY-MM-DD, Asia/Kuala_Lumpur
  total: number;
  completed: number;
  tasks: WidgetPlannerTask[]; // sorted by incomplete first, then priority
  notePreview?: string;
}

export interface WidgetData {
  schemaVersion: 1;
  generatedAt: string;
  timezone: 'Asia/Kuala_Lumpur';
  language: 'ms' | 'en';
  theme: 'light' | 'dark' | 'system';
  location: {
    stateCode: string; stateName: string;
    zoneCode: string; zoneName: string; schoolGroup: 'A' | 'B';
  };
  today: {
    date: string; weekdayMs: string; weekdayEn: string;
    hijri: { day: number; month: number; monthNameMs: string;
             monthNameEn: string; year: number; labelMs: string; labelEn: string };
    isPublicHoliday: boolean; isStateHoliday: boolean; isSchoolBreak: boolean;
    events: { title: string; category: WidgetCategory; start: string; end: string }[];
  };
  prayerDays: WidgetPrayerDay[]; // today .. +13 days, official JAKIM only
  month: {
    year: number; month: number; nameMs: string; nameEn: string;
    days: { date: string; day: number; inMonth: boolean; isToday: boolean;
            markers: WidgetCategory[] }[]; // always 42, Monday-first
  };
  upcomingHolidays: { title: string; date: string; end: string;
    weekdayMs: string; weekdayEn: string; daysUntil: number;
    scope: 'federal' | 'state'; states: string[] }[];
  upcomingSchoolBreaks: { title: string; date: string; end: string;
    daysUntil: number; group: 'A' | 'B' }[];
  personalUpcoming: { title: string; date: string; startTime: string | null }[];
  planner?: WidgetPlanner;
  status: { lastUpdatedAt: string; prayerUpdatedAt: string | null;
            prayerSource: 'live' | 'cache' | 'none'; prayerZone: string };
}

export interface KalendarWidgetPlugin {
  syncData(options: { json: string }): Promise<{ ok: boolean }>;
  getData(): Promise<{ json: string | null }>;
  setGlassMode(options: { mode: 'auto' | 'cerah' | 'gelap' }): Promise<{ ok: boolean; mode: string; isDark: boolean }>;
  getGlassMode(): Promise<{ mode: 'auto' | 'cerah' | 'gelap'; isDark: boolean }>;
}

export const KalendarWidget =
  registerPlugin<KalendarWidgetPlugin>('KalendarWidget');
