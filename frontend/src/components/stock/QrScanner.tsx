import { useCallback, useEffect, useRef, useState } from 'react';
import { Alert, Button, Input, Select, Space, Tooltip, Typography } from 'antd';
import { BulbFilled, BulbOutlined, CameraOutlined, PauseCircleOutlined, SwapOutlined } from '@ant-design/icons';
import type { IScannerControls } from '@zxing/browser';
import { scanFeedback } from './feedback';
import styles from './stock.module.css';

export interface QrScannerProps {
  /** 识别到码(或手动输入)时回调; 同一码 2.5 秒内只回调一次 */
  onDetected: (code: string) => void;
  /** 是否启用摄像头(弹窗关闭/页面切走时传 false 释放摄像头) */
  active?: boolean;
  /** 预览区高度 */
  height?: number | string;
  /** 是否显示手动输入框 */
  manualInput?: boolean;
  manualPlaceholder?: string;
  /** 额外放在手动输入行右侧的内容(如"搜索材料"按钮) */
  extra?: React.ReactNode;
}

type CamState = 'idle' | 'starting' | 'running' | 'error' | 'unsupported';

const DEDUPE_MS = 2500;
const LAST_CAM = 'czt-last-camera';

function describeError(e: unknown): string {
  const name = (e as { name?: string })?.name ?? '';
  switch (name) {
    case 'NotAllowedError':
    case 'PermissionDeniedError':
    case 'SecurityError':
      return '摄像头权限被拒绝: 请在浏览器地址栏左侧的"网站设置"中允许使用摄像头后点击"重新开启"';
    case 'NotFoundError':
    case 'DevicesNotFoundError':
    case 'OverconstrainedError':
      return '未检测到可用摄像头: 请使用下方手动输入编码或搜索材料';
    case 'NotReadableError':
    case 'TrackStartError':
      return '摄像头被其他应用占用: 请关闭其他使用摄像头的应用后重试';
    case 'NotSupportedError':
    case 'TypeError':
      return '当前浏览器不支持调用摄像头(请使用 HTTPS 访问, 或改用 Chrome/Safari/微信), 可用下方手动输入或搜索';
    case 'AbortError':
      return '摄像头启动被中断, 请重试';
    default:
      return `摄像头启动失败${(e as Error)?.message ? `: ${(e as Error).message}` : ''}`;
  }
}

/**
 * 摄像头连续扫码组件(@zxing/browser BrowserMultiFormatReader)。
 * - 默认后置摄像头(facingMode=environment), 记住上次选择, 支持切换摄像头;
 * - 支持闪光灯(仅部分 Android Chrome 支持 torch);
 * - 非 HTTPS / 无摄像头 / 权限拒绝时给出提示, 并始终保留手动输入回退;
 * - 页面隐藏时自动释放摄像头, 返回后自动恢复。
 */
export default function QrScanner({
  onDetected,
  active = true,
  height = 260,
  manualInput = true,
  manualPlaceholder = '手动输入 / 扫码枪录入编码, 回车确认',
  extra,
}: QrScannerProps) {
  const videoRef = useRef<HTMLVideoElement>(null);
  const controlsRef = useRef<IScannerControls | null>(null);
  const lastRef = useRef<{ code: string; at: number }>({ code: '', at: 0 });
  const cbRef = useRef(onDetected);
  cbRef.current = onDetected;

  const secure = typeof window !== 'undefined' && (window.isSecureContext || location.hostname === 'localhost');
  const supported = secure && typeof navigator !== 'undefined' && !!navigator.mediaDevices?.getUserMedia;

  const [state, setState] = useState<CamState>(supported ? 'idle' : 'unsupported');
  const [error, setError] = useState<string>();
  const [devices, setDevices] = useState<MediaDeviceInfo[]>([]);
  const [deviceId, setDeviceId] = useState<string | undefined>(() => localStorage.getItem(LAST_CAM) ?? undefined);
  const [torchOk, setTorchOk] = useState(false);
  const [torchOn, setTorchOn] = useState(false);
  const [paused, setPaused] = useState(false);
  const [visible, setVisible] = useState(() => typeof document === 'undefined' || !document.hidden);
  const [retry, setRetry] = useState(0);
  const [manual, setManual] = useState('');
  const [flash, setFlash] = useState(false);

  const emit = useCallback((raw: string) => {
    const code = raw.trim();
    if (!code) return;
    const now = Date.now();
    if (code === lastRef.current.code && now - lastRef.current.at < DEDUPE_MS) return;
    lastRef.current = { code, at: now };
    scanFeedback(true);
    setFlash(true);
    setTimeout(() => setFlash(false), 300);
    cbRef.current(code);
  }, []);

  useEffect(() => {
    const onVis = () => setVisible(!document.hidden);
    document.addEventListener('visibilitychange', onVis);
    return () => document.removeEventListener('visibilitychange', onVis);
  }, []);

  useEffect(() => {
    if (!supported) return;
    if (!active || !visible || paused) {
      setState('idle');
      return;
    }
    let cancelled = false;
    setState('starting');
    setError(undefined);
    setTorchOk(false);
    setTorchOn(false);
    (async () => {
      try {
        const [{ BrowserMultiFormatReader }, { DecodeHintType, BarcodeFormat }] = await Promise.all([
          import('@zxing/browser'),
          import('@zxing/library'),
        ]);
        const hints = new Map();
        hints.set(DecodeHintType.POSSIBLE_FORMATS, [
          BarcodeFormat.QR_CODE,
          BarcodeFormat.CODE_128,
          BarcodeFormat.EAN_13,
          BarcodeFormat.EAN_8,
          BarcodeFormat.CODE_39,
          BarcodeFormat.DATA_MATRIX,
        ]);
        const reader = new BrowserMultiFormatReader(hints, { delayBetweenScanAttempts: 120, delayBetweenScanSuccess: 600 });
        const video: MediaTrackConstraints = deviceId
          ? { deviceId: { exact: deviceId } }
          : { facingMode: { ideal: 'environment' }, width: { ideal: 1280 }, height: { ideal: 720 } };
        const controls = await reader.decodeFromConstraints({ video, audio: false }, videoRef.current ?? undefined, (result) => {
          if (result) emit(result.getText());
        });
        if (cancelled) {
          controls.stop();
          return;
        }
        controlsRef.current = controls;
        setTorchOk(typeof controls.switchTorch === 'function');
        setState('running');
        // 授权后才能拿到设备标签
        try {
          const list = (await navigator.mediaDevices.enumerateDevices()).filter((d) => d.kind === 'videoinput');
          if (!cancelled) setDevices(list);
        } catch {
          /* ignore */
        }
      } catch (e) {
        if (cancelled) return;
        // 记住的摄像头不存在了: 清除后用默认摄像头重试一次
        if (deviceId && (e as { name?: string })?.name === 'OverconstrainedError') {
          localStorage.removeItem(LAST_CAM);
          setDeviceId(undefined);
          return;
        }
        setError(describeError(e));
        setState('error');
      }
    })();
    return () => {
      cancelled = true;
      controlsRef.current?.stop();
      controlsRef.current = null;
    };
  }, [supported, active, visible, paused, deviceId, retry, emit]);

  const switchCamera = () => {
    if (devices.length < 2) return;
    const idx = devices.findIndex((d) => d.deviceId === deviceId);
    const next = devices[(idx + 1) % devices.length];
    localStorage.setItem(LAST_CAM, next.deviceId);
    setDeviceId(next.deviceId);
  };

  const toggleTorch = async () => {
    try {
      await controlsRef.current?.switchTorch?.(!torchOn);
      setTorchOn(!torchOn);
    } catch {
      setTorchOk(false);
    }
  };

  const submitManual = () => {
    const v = manual.trim();
    if (!v) return;
    lastRef.current = { code: '', at: 0 }; // 手动输入不去重
    emit(v);
    setManual('');
  };

  return (
    <div className={styles.scanner}>
      {state === 'unsupported' ? (
        <Alert
          type="warning"
          showIcon
          message="当前环境无法调用摄像头"
          description={
            !secure
              ? '浏览器只允许在 HTTPS 或 localhost 下使用摄像头。请通过 https:// 地址访问本系统, 或使用下方手动输入/搜索。'
              : '当前浏览器不支持摄像头访问, 请更换 Chrome / Safari / 微信内置浏览器, 或使用下方手动输入/搜索。'
          }
          style={{ marginBottom: 12 }}
        />
      ) : (
        <div className={`${styles.preview} ${flash ? styles.flash : ''}`} style={{ height }}>
          <video ref={videoRef} className={styles.video} muted playsInline autoPlay />
          {state === 'running' && (
            <div className={styles.frame}>
              <span className={styles.laser} />
            </div>
          )}
          {state !== 'running' && (
            <div className={styles.overlay}>
              {state === 'starting' && <Typography.Text style={{ color: '#fff' }}>正在启动摄像头…</Typography.Text>}
              {state === 'idle' && paused && (
                <Button icon={<CameraOutlined />} onClick={() => setPaused(false)} size="large">继续扫码</Button>
              )}
              {state === 'idle' && !paused && !active && <Typography.Text style={{ color: '#fff' }}>摄像头未开启</Typography.Text>}
              {state === 'error' && (
                <Space direction="vertical" align="center" style={{ padding: 16 }}>
                  <Typography.Text style={{ color: '#fff', textAlign: 'center' }}>{error}</Typography.Text>
                  <Button icon={<CameraOutlined />} onClick={() => setRetry((n) => n + 1)}>重新开启</Button>
                </Space>
              )}
            </div>
          )}
          {state === 'running' && (
            <div className={styles.toolbar}>
              {devices.length > 1 && (
                <Tooltip title="切换摄像头">
                  <Button shape="circle" icon={<SwapOutlined />} onClick={switchCamera} />
                </Tooltip>
              )}
              {torchOk && (
                <Tooltip title={torchOn ? '关闭闪光灯' : '打开闪光灯'}>
                  <Button shape="circle" icon={torchOn ? <BulbFilled style={{ color: '#faad14' }} /> : <BulbOutlined />} onClick={toggleTorch} />
                </Tooltip>
              )}
              <Tooltip title="暂停扫码(释放摄像头)">
                <Button
                  shape="circle"
                  icon={<PauseCircleOutlined />}
                  onClick={() => {
                    setPaused(true);
                    setState('idle');
                  }}
                />
              </Tooltip>
            </div>
          )}
          {state === 'running' && devices.length > 1 && (
            <Select
              size="small"
              className={styles.camSelect}
              value={deviceId}
              placeholder="选择摄像头"
              popupMatchSelectWidth={false}
              onChange={(v) => {
                localStorage.setItem(LAST_CAM, v);
                setDeviceId(v);
              }}
              options={devices.map((d, i) => ({ value: d.deviceId, label: d.label || `摄像头 ${i + 1}` }))}
            />
          )}
        </div>
      )}
      {manualInput && (
        <Space.Compact style={{ width: '100%', marginTop: 8 }}>
          <Input
            size="large"
            allowClear
            value={manual}
            onChange={(e) => setManual(e.target.value)}
            onPressEnter={submitManual}
            placeholder={manualPlaceholder}
            inputMode="text"
            autoCapitalize="characters"
          />
          <Button size="large" type="primary" onClick={submitManual}>确定</Button>
          {extra}
        </Space.Compact>
      )}
    </div>
  );
}
