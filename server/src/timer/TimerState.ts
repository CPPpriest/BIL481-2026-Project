import type { StudyTimer } from './StudyTimer';

export type TimerStateName = 'IDLE' | 'RUNNING' | 'PAUSED';

export interface TimerSnapshot {
  state: TimerStateName;
  activeDurationSec: number;
  pausedCount: number;
}

/**
 * State Pattern arayüzü (UC2: FR-6, FR-7, Design Document 3.2).
 */
export interface TimerState {
  readonly name: TimerStateName;
  start(timer: StudyTimer): void;
  pause(timer: StudyTimer, isAuto?: boolean): void;
  resume(timer: StudyTimer): void;
  finish(timer: StudyTimer): void;
}