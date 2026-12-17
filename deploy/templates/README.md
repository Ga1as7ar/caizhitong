# 外部报表模板目录

挂载到后端容器 `/app/templates`（`REPORT_TEMPLATE_DIR=/app/templates`）。

财务模板变更时，把新的 `.xlsx` 模板以**与内置模板相同的文件名**放到本目录，执行
`docker compose restart backend`（或等待缓存过期）即可生效，无需重新构建镜像。
内置模板位于后端 `classpath:templates/report/`，文件名与占位符说明见模块 C 文档。
