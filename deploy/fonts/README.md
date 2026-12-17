# PDF 中文字体目录

挂载到后端容器 `/app/fonts`。如需替换 PDF 报表/标签字体，把 TTF/OTF 字体文件（如 `NotoSansSC-Regular.otf`）
放到本目录，并在 `deploy/.env` 设置 `REPORT_FONT_PATH=/app/fonts/NotoSansSC-Regular.otf`。
为空时使用后端内置字体。请注意字体授权（推荐 Noto Sans SC / 思源黑体，SIL OFL 协议）。
