import { create } from 'zustand';
import { persist } from 'zustand/middleware';

interface AppState {
  /** 新手模式: 页面显示操作引导与提示 */
  noviceMode: boolean;
  setNoviceMode: (v: boolean) => void;
  /** 当前选中学期(报表等页面默认值) */
  semesterCode?: string;
  setSemesterCode: (c?: string) => void;
}

export const useAppStore = create<AppState>()(
  persist(
    (set) => ({
      noviceMode: true,
      setNoviceMode: (v) => set({ noviceMode: v }),
      setSemesterCode: (c) => set({ semesterCode: c }),
    }),
    { name: 'czt-app' },
  ),
);
