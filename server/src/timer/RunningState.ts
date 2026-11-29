import { IdleState } from './IdleState';
import { PausedState } from './PausedState';
import type { StudyTimer } from './StudyTimer';
import { TimerState } from './TimerState';

export class RunningState implements TimerState {
  readonly name = 'RUNNING' as const;

  start(_timer: StudyTimer): void {
    // Zaten çalışıyor
  }

  pause(timer: StudyTimer, isAuto: boolean = false): void {
    timer.haltRun(isAuto);
    timer.setState(new PausedState(isAuto));
  }

  resume(_timer: StudyTimer): void {
    // Zaten çalışıyor
  }

  finish(timer: StudyTimer): void {
    timer.haltRun(false);
    timer.setState(new IdleState());
  }
}