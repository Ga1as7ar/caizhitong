/** 扫码成功反馈: 震动 + 短促提示音(静音/不支持时静默忽略) */
let ctx: AudioContext | undefined;

export function scanFeedback(ok = true) {
  try {
    navigator.vibrate?.(ok ? 80 : [60, 60, 60]);
  } catch {
    /* iOS Safari 不支持 vibrate */
  }
  try {
    const AC = window.AudioContext ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!AC) return;
    ctx ??= new AC();
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.value = ok ? 1320 : 330;
    gain.gain.setValueAtTime(0.15, ctx.currentTime);
    gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + 0.15);
    osc.connect(gain).connect(ctx.destination);
    osc.start();
    osc.stop(ctx.currentTime + 0.16);
  } catch {
    /* ignore */
  }
}
