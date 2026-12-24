# 研迹 ResearchDesk

研迹是一款面向科研学习者的医学文献阅读工作台。它把查找论文、对照研究方法和核验原文串成一条阅读路径。这里是学习科研赛道评审所用的源码快照。

- [免登录体验](https://love.coldsnow123.me/judge.html)。可核对引文页码、检查证据不足、保存临时证据笔记和比较研究方法。
- [公网工作台](https://love.coldsnow123.me)。可检索公开题录并查看方法矩阵。
- [作品帖及提交材料](https://forum.trae.cn/t/topic/618193)。
- [演示视频](https://www.bilibili.com/video/BV1SEStzqEbt/)。

## 查看源码

前端位于 [frontend/src](frontend/src)，Spring Boot 后端位于 [src/main/java/com/medevidence](src/main/java/com/medevidence)，独立 HTML 位于 [frontend/public/judge.html](frontend/public/judge.html)，自动化测试位于 [src/test/java/com/medevidence](src/test/java/com/medevidence)。

## 本地启动

需要 Java 21、Maven 和 Node.js。Windows 可在仓库根目录用 PowerShell 运行以下命令。构建脚本会安装和构建前端，再打包后端。

```powershell
powershell -ExecutionPolicy Bypass -File ./build-release.ps1
```

用 `mvn test` 执行后端测试。也可直接用浏览器打开独立 HTML，离线体验合成教学论文的证据核验。系统用于文献阅读和教学，不提供诊疗建议。
