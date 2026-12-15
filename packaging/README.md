# 发布顺序

本轮发布 core `0.0.8`、主程序 `0.0.12`、OneBot `0.0.10` 和 QQ 官方机器人 `0.0.4`。新网关要求 API 6；主程序兼容 API 5，合集继续使用已发布的 Bilibili `0.0.9` 和微博 `0.0.6`。

1. 先发布新 core，确认 Maven Central 可获取对应版本。本地 composite build 成功不代表远程依赖已发布。
2. 发布两个新网关，确认各自的 Release 都有 `*-all.jar`、`*.sha256` 和从 JAR 导出的 `plugin.yml`。网关 CI 不把 API 6 的 Release 设为 GitHub Latest，照顾仍缓存旧下载清单的主程序。
3. 核对 `plugins/catalog.json` 的 API 5/6 映射和 `official-plugins.lock.json` 的版本、标签、文件名及 API。合集打包逐个校验 JAR 内的插件 ID、版本和 API 是否与锁定项一致。
4. 最后发布主程序，其 CI 会生成启动包、插件合集、校验和及 Docker 镜像。

不要移动或覆盖已经公开的旧版本标签。远程 CI 独立检出各仓库，不能依赖开发机的 Maven Local 或相邻 core 源码。

`plugins/catalog.json` 保留 `release.tag` 的 API 3 兼容标签和各插件的 API 4 映射。网关的 API 5 下载固定为 OneBot `v0.0.9` 和 QQ 官方机器人 `v0.0.3`，API 6 使用明确的版本标签；升级网关版本时同时更新 API 6 映射和合集清单。发布源暂没有 API 6 映射时，新主程序仍可选择 API 5 版本。

本地打包检查：

```text
python -m pip install -r scripts/requirements-release.txt
python -m unittest discover -s scripts -p "test_*.py"
python scripts/validate-plugin-package.py packaging/official-plugins.lock.json <插件JAR目录>
```
