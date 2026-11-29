import { RunningState } from './RunningState';
import type { StudyTimer } from './StudyTimer';
import { TimerState } from './TimerState';

export class IdleState implements TimerState {
  readonly name = 'IDLE' as const;

  start(timer: StudyTimer): void {
    timer.beginRun();
    timer.setState(new RunningState());
  }

  pause(_timer: StudyTimer, _isAuto?: boolean): void {
    // Boştayken duraklatılamaz
  }

  resume(_timer: StudyTimer): void {
    // Boştayken devam ettirilemez
  }

  finish(_timer: StudyTimer): void {
    // Boştayken bitirilemez
  }
}