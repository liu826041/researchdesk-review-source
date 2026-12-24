# 研迹 ResearchDesk

研迹是一款面向科研学习者的医学文献阅读工作台。它把查找论文、对照研究方法和核验原文串成一条阅读路径。这里提供学习科研赛道的评审源码和材料。

## 评审入口与材料

| 评审任务 | 入口 | 内容 |
| --- | --- | --- |
| 在线复现 | [免登录评审页](https://love.coldsnow123.me/judge.html) | 无需账号或访问码，可核对引文页码、检查证据不足和比较研究方法。 |
| 体验完整作品 | [公网工作台](https://love.coldsnow123.me) | 检索公开题录，查看方法矩阵并回查论文中的方法原段。 |
| 观看演示 | [B 站视频（04:56）](https://www.bilibili.com/video/BV1SEStzqEbt/) | 从公开检索到方法对照、原页核验和 TRAE 实践。 |
| 阅读作品说明 | [创作思路说明 PDF](review-materials/researchdesk-project-report.pdf) | 作品目标、功能、实现与评审说明。 |
| 断网复现 | [下载独立交互 HTML ZIP](https://raw.githubusercontent.com/liu826041/researchdesk-review-source/main/review-materials/researchdesk-offline-review.zip) | 解压后用浏览器打开 `index.html`，无需安装、启动服务或连接网络。 |
| 查阅补充图 | [下载复现补充截图 ZIP](https://raw.githubusercontent.com/liu826041/researchdesk-review-source/main/review-materials/researchdesk-review-screenshots.zip) | 含方法矩阵、原段回查、错页与证据不足等实测画面。 |
| 查看最新复验 | [12 月 25 日复验记录与 4 张实测图](review-materials/recheck-20261225/README.md) | 核对匿名访问、断网交互、检索题名与方法原段。 |
| 下载原整包 | [百度网盘 ZIP](https://pan.baidu.com/s/1Y96_60xkjsFAhAnblzyHkg?pwd=7rgd) | 提取码 `7rgd`。含报告、PPT、演示视频、Windows 版、离线 HTML 与源码；新增复验材料见上一行。 |
| 查看参赛帖 | [TRAE 官方社区原帖](https://forum.trae.cn/t/topic/618193) | 正文、验收步骤、视频时间轴及 TRAE 会话编号。 |

打开免登录评审页，点「核验当前页」，应提示第 1 页不匹配、原句位于第 2 页；点「回到第 2 页」，应显示逐字核验通过；点「查两篇论文」，应提示两篇合成教学论文均未命中该查询词。未命中不能据此认定事件未发生。

## 查看源码

前端位于 [frontend/src](frontend/src)，Spring Boot 后端位于 [src/main/java/com/medevidence](src/main/java/com/medevidence)，独立 HTML 位于 [frontend/public/judge.html](frontend/public/judge.html)，自动化测试位于 [src/test/java/com/medevidence](src/test/java/com/medevidence)。

## 本地启动

需要 Java 21、Maven 和 Node.js。Windows 可在仓库根目录用 PowerShell 运行以下命令。构建脚本会安装和构建前端，再打包后端。

```powershell
powershell -ExecutionPolicy Bypass -File ./build-release.ps1
```

用 `mvn test` 执行后端测试。系统用于文献阅读和教学，不提供诊疗建议。
