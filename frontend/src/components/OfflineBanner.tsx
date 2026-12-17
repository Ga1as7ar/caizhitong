import { Alert } from 'antd';
import { useOnline } from '@/hooks/useOnline';

export default function OfflineBanner() {
  const online = useOnline();
  if (online) return null;
  return (
    <Alert
      banner
      type="warning"
      message="当前处于离线状态: 可浏览已缓存数据, 领用/归还操作将暂存本地并在联网后自动提交"
      style={{ position: 'fixed', top: 0, left: 0, right: 0, zIndex: 2000 }}
    />
  );
}
