---
alwaysApply: true
scene: git_message
---

# CleanWeather 提交信息规范

依据本仓库历史提交风格沉淀，用于保证手动/AI 生成提交信息的一致性。

## 主题行（subject）

格式：`<type>: <中文摘要>`

- `type` 取值：`feat`（新功能）/ `fix`（缺陷修复）/ `chore`（构建、配置、杂项）/ `docs`（仅文档）
- 摘要用中文书写，概括本次提交主线，不超过约 30 字，不以句号结尾
- 一个版本包含多个功能点时，用顿号「、」并列（最多 3~4 个），如：
  `feat: 定位精度升级、MSN 搜索体验、设置中心与自动更新 (v1.0.3)`
- 发版提交（versionCode/versionName 变化）在主题末尾附加 ` (vX.Y.Z)`；
  非发版的普通提交不附加版本号

## 正文（body）

- 发版提交必须写正文；小修复建议写；纯 chore 可省略
- 每个变更点一行，以 `- ` 开头，写清「改了什么 + 为什么/效果」，
  必要时点出关键类名或用户可感知的行为变化
- 正文最后一行写版本号变化，二选一：
  - `versionCode N / versionName X.Y.Z`
  - `版本号 A.B.C -> X.Y.Z`

## 禁止事项

- 不使用英文摘要、不混用中英标点
- 不写「update files」「修复 bug」这类无信息量描述
- 不在提交信息中出现密钥、内网地址等敏感内容

## 历史范例（供对照）

```
feat: 定位精度升级、MSN 搜索体验、设置中心与自动更新 (v1.0.3)

- 定位：自动匹配最近可添加地址（道路/乡镇级），环形采样反查细粒度实体
- 搜索：切换到 /locations/search，300ms 防抖输入联想，对齐 MSN 体验
- 设置中心：自动检查升级、通知/精准定位权限、手动检查、版本、分享、作者与 GitHub
- 自动更新：启动检查、更新提示框、前台服务后台下载、通知栏进度、安装后清理
- 版本号 1.0.3 (versionCode 4)
```

```
fix: 修复主页渲染空指针导致的闪退 (v1.0.2)

- MainActivity.bindViews() 漏绑定 R.id.footer，导致 render() 末尾
  footer.setText() 触发 NullPointerException，天气加载成功后立即闪退
- 补上 footer = findViewById(R.id.footer)，并在 render() 中增加判空防御
- versionCode 3 / versionName 1.0.2
```
