import { StudySession } from '../models/StudySession';
import { IdleState } from './IdleState';
import { PausedState } from './PausedState';
import { TimerSnapshot, TimerState } from './TimerState';

//sayaç durumu
export class StudyTimer {
  private currentState: TimerState = new IdleState();
  private accumulatedSec: number = 0;
  private runStartedAtMs: number | null = null;
  private pausedCount: number = 0;

  constructor(
    public readonly userId: number,
    private readonly nowMs: () => number = () => Date.now(),
  ) {}

  setState(state: TimerState): void {
    this.currentState = state;
  }

  getStateName(): TimerSnapshot['state'] {
    return this.currentState.name;
  }

  isAutoPaused(): boolean {
    return this.currentState instanceof PausedState && this.currentState.isAutoPaused;
  }

  getPausedCount(): number {
    return this.pausedCount;
  }

  /*aktif çalışma süresi (saniye cinsinden,duraklatma süreleri exclusive)*/
  getActiveDuration(): number {
    if (this.runStartedAtMs === null) {
      return Math.floor(this.accumulatedSec);
    }
    const currentRunSec = Math.max(0, (this.nowMs() - this.runStartedAtMs) / 1000);
    return Math.floor(this.accumulatedSec + currentRunSec);
  }

  getSnapshot(): TimerSnapshot {
    return {
      state: this.currentState.name,
      activeDurationSec: this.getActiveDuration(),
      pausedCount: this.pausedCount,
    };
  }

  startTimer(): void {
    if (this.currentState instanceof IdleState) {
      this.accumulatedSec = 0;
      this.pausedCount = 0;
      this.runStartedAtMs = null;
    }
    this.currentState.start(this);
  }

  pauseTimer(): void {
    this.currentState.pause(this, false);
  }

  //Anti-cheat otomatik duraklatma:sekme gizlendiğinde çalışcak
  autoPauseTimer(): void {
    this.currentState.pause(this, true);
  }

  resumeTimer(): void {
    this.currentState.resume(this);
  }

  /* Oturumu bitirir ve PointService.awardPoints() ile veritabanı kaydı için
   * StudySession döndürür. Sayaç IDLE durumundaysa null */
  finishTimer(): StudySession | null {
    if (this.currentState instanceof IdleState) {
      return null;
    }
    this.currentState.finish(this);
    const activeDurationSec = Math.floor(this.accumulatedSec);
    const pausedCount = this.pausedCount;

    //yeni oturum için sayaçları sıfırla
    this.accumulatedSec = 0;
    this.runStartedAtMs = null;
    this.pausedCount = 0;

    return new StudySession(0, this.userId, activeDurationSec, new Date(this.nowMs()), pausedCount, 0);
  }

  /** @internal RunningState'e geçerken durum sınıfları tarafından çağrılır */
  beginRun(): void {
    if (this.runStartedAtMs === null) {
      this.runStartedAtMs = this.nowMs();
    }
  }

  /** @internal RunningState'den çıkarken durum sınıfları tarafından çağrılır */
  haltRun(isAuto: boolean): void {
    if (this.runStartedAtMs !== null) {
      this.accumulatedSec += Math.max(0, (this.nowMs() - this.runStartedAtMs) / 1000);
      this.runStartedAtMs = null;
    }
    if (isAuto) {
      this.pausedCount += 1;
    }
  }
}