import { useCallback, useRef, useState } from 'react';
import { App } from 'antd';
import { ApiError } from '@/api/request';
import type { ItemVO, ScanResultVO } from '@/api/types';
import { friendlyMessage } from '@/utils/bizError';
import { resolveScan } from '@/utils/offline/scanCache';
import { scanFeedback } from './feedback';
import { itemToScanResult } from './batches';
import { addScanResult, type CartLine } from './cart';

/** 购物车状态 + 扫码/搜索加入逻辑(扫码页与 PC 领用页共用) */
export function useCart() {
  const { message } = App.useApp();
  const [lines, setLinesState] = useState<CartLine[]>([]);
  const linesRef = useRef<CartLine[]>([]);
  const setLines = useCallback((l: CartLine[]) => {
    linesRef.current = l;
    setLinesState(l);
  }, []);
  const [highlight, setHighlight] = useState<string>();
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [resolving, setResolving] = useState(false);
  /** 最近一次扫码解析失败的码(用于提示手动选择) */
  const [failedCode, setFailedCode] = useState<string>();

  const addResult = useCallback(
    (r: ScanResultVO, offline = false) => {
      if (r.item.totalStock <= 0 && r.availableBatches.length === 0 && !offline) {
        message.warning(`${r.item.name} 当前无库存`);
        scanFeedback(false);
        return;
      }
      // 用 ref 取最新值, 避免在 setState 更新函数中产生副作用(StrictMode 下会执行两次)
      const res = addScanResult(linesRef.current, r);
      linesRef.current = res.lines;
      setLines(res.lines);
      setHighlight(res.key);
      message.success({
        content: `${res.merged ? '数量 +1' : '已加入'}: ${r.item.name}${offline ? '（离线缓存数据）' : ''}`,
        duration: 1.2,
      });
      setErrors({});
      setFailedCode(undefined);
    },
    [message, setLines],
  );

  const onCode = useCallback(
    async (code: string) => {
      setResolving(true);
      try {
        const { data, offline } = await resolveScan(code);
        addResult(data, offline);
      } catch (e) {
        scanFeedback(false);
        setFailedCode(code);
        message.error(friendlyMessage(e));
        if (!(e instanceof ApiError)) throw e;
      } finally {
        setResolving(false);
      }
    },
    [addResult, message],
  );

  const onPickItem = useCallback(
    async (item: ItemVO) => {
      try {
        addResult(await itemToScanResult(item.id));
      } catch {
        // 离线时没有详情: 直接按材料加入, 批次由后端 FEFO 分配
        addResult({ type: 'ITEM', item, availableBatches: [] }, true);
      }
    },
    [addResult],
  );

  const reset = useCallback(() => {
    setLines([]);
    setErrors({});
    setHighlight(undefined);
  }, [setLines]);

  return { lines, setLines, highlight, errors, setErrors, resolving, failedCode, onCode, onPickItem, reset };
}
