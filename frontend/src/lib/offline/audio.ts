/**
 * Audio feedback. Tries local mp3 assets first and falls back to a WebAudio
 * beep so the PWA never depends on a network round-trip for feedback.
 */
export type SoundKind = 'liberado' | 'negado';

export function playSound(kind: SoundKind): void {
  if (typeof window === 'undefined') {
    return;
  }

  const src = kind === 'liberado' ? '/sounds/liberado.mp3' : '/sounds/negado.mp3';
  try {
    const audio = new Audio(src);
    void audio.play().catch(() => beep(kind));
  } catch {
    beep(kind);
  }
}

function beep(kind: SoundKind): void {
  try {
    const AudioContextCtor =
      window.AudioContext ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!AudioContextCtor) {
      return;
    }
    const context = new AudioContextCtor();
    const oscillator = context.createOscillator();
    const gain = context.createGain();
    oscillator.type = 'sine';
    oscillator.frequency.value = kind === 'liberado' ? 880 : 220;
    gain.gain.value = 0.08;
    oscillator.connect(gain);
    gain.connect(context.destination);
    oscillator.start();
    oscillator.stop(context.currentTime + 0.18);
    oscillator.onended = () => void context.close();
  } catch {
    // Audio is best-effort feedback only.
  }
}
