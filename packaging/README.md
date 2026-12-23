# 发布顺序

本轮发布 Core `0.0.9`、QQ 官方机器人 `0.0.5` 和主程序 `0.0.13`。主程序兼容插件 API 5、6、7。合集另含 OneBot `0.0.10`（API 6）、Bilibili `0.0.10` 和微博 `0.0.6`（API 5）。

1. 先发布新 core，确认 Maven Central 可获取对应版本。本地 composite build 成功不代表远程依赖已发布。
2. 发布 QQ 官方机器人 `v0.0.5`（API 7），确认 Release 有 `*-all.jar`、`*.sha256` 和从 JAR 导出的 `plugin.yml`。保留 `make_latest: false`，避免缓存旧下载清单的主程序获取不兼容的插件。
3. 核对 `plugins/catalog.json` 的 API 5/6/7 映射和 `official-plugins.lock.json` 的版本、标签、文件名及 API。合集打包逐个校验 JAR 内的插件 ID、版本和 API 是否与锁定项一致。
4. 最后发布主程序，其 CI 会生成启动包、插件合集、校验和及 Docker 镜像。

不要移动或覆盖已经公开的旧版本标签。远程 CI 独立检出各仓库，不能依赖开发机的 Maven Local 或相邻 core 源码。

保留 `plugins/catalog.json` 中的旧版标签和各 API 主版本映射。QQ 官方机器人在 API 7 下使用 `v0.0.5`，API 6 仍使用 `v0.0.4`。OneBot 继续使用 API 6 的 `v0.0.10`，并在合集锁文件中显式指定 `6.0.0`。

本地打包检查：

```text
python -m pip install -r scripts/requirements-release.txt
python -m unittest discover -s scripts -p "test_*.py"
python scripts/validate-plugin-package.py packaging/official-plugins.lock.json <插件JAR目录>
```
