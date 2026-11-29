import { IdleState } from './IdleState';
import { RunningState } from './RunningState';
import type { StudyTimer } from './StudyTimer';
import { TimerState } from './TimerState';

export class PausedState implements TimerState {
  readonly name = 'PAUSED' as const;

  constructor(public readonly isAutoPaused: boolean = false) {}

  start(_timer: StudyTimer): void {
    // Duraklatılmış sayaç start ile değil resume ile devam eder
  }

  pause(_timer: StudyTimer, _isAuto?: boolean): void {
    // Zaten duraklatılmış (aynı anda iki autoPause gelirse pausedCount çift artmaz)
  }

  resume(timer: StudyTimer): void {
    timer.beginRun();
    timer.setState(new RunningState());
  }

  finish(timer: StudyTimer): void {
    timer.setState(new IdleState());
  }
}