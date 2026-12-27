<div align="center">

# BiliRust

**轻量、清爽、三端独立设计的开源 Android 哔哩哔哩第三方客户端**

[简体中文](README.md) · [English](README_EN.md) · [产品主页](https://wstc32.github.io/bilirust/) · [Releases 下载](https://github.com/wstc32/bilirust/releases)

[![License: GPL-3.0-or-later](https://img.shields.io/badge/License-GPL--3.0--or--later-FB7299.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%20%7C%20Tablet%20%7C%20TV-3DDC84.svg)](https://wstc32.github.io/bilirust/)

</div>

---

## 项目简介

**BiliRust** 是一套面向日常观影与多设备协同打造的开源 Android 第三方客户端套件。与将同一套手机界面简单拉伸到平板或电视的做法不同，BiliRust 从交互逻辑、导航结构到播放器布局，分别为 **手机（BiliRust Go）**、**平板（BiliRust HD）** 与 **智能电视 / 盒子（BiliRust TV）** 独立设计了三个版本。

我们希望它回归「看视频」本身：界面干净通透、没有冗余信息流与广告干扰、内存与电量占用极低，无论是在老旧机型、280dp 紧凑分屏小窗，还是在折叠屏、大屏平板与 4K / 8K 客厅电视上，都能保持跟手、顺滑、护眼的观影体验。

> **致谢**：本项目在功能设计与开源合规原则上参考了优秀开源项目 [**PiliPlus**](https://github.com/bggRGjQaUbCoE/PiliPlus)，谨向开源社区与所有贡献者致敬。

---

## 实机界面预览（游客模式）

### 手机版 · BiliRust Go
<p align="center">
  <img src="docs/screenshots/go-home.jpg" width="270" alt="BiliRust Go 首页" />
  &nbsp;&nbsp;&nbsp;
  <img src="docs/screenshots/go-columns.jpg" width="270" alt="BiliRust Go 长按自定义网格列数" />
</p>

### 平板版 · BiliRust HD
<p align="center">
  <img src="docs/screenshots/hd-home.jpg" width="48%" alt="BiliRust HD 平板首页" />
  &nbsp;
  <img src="docs/screenshots/hd-player.jpg" width="48%" alt="BiliRust HD 双栏播放与弹幕" />
</p>

### 电视版 · BiliRust TV
<p align="center">
  <img src="docs/screenshots/tv-home.jpg" width="82%" alt="BiliRust TV 客厅影院首页" />
</p>

---

## 三端版本特色

### BiliRust Go（手机 / 折叠屏版）
- **清爽双主题**：提供「纯白樱花粉」清爽日间主题与护眼深色模式，切换自然不刺眼。
- **单手友好与流畅浏览**：支持下拉刷新、无缝向下浏览内容；未登录状态下点击「动态」会自动引导登录，登录完成后直达关注列表。
- **自由定制网格密度**：默认按屏幕宽度自动适配，**长按底部导航栏或顶栏分类胶囊**，可为首页、热门、动态、直播分别设定 `自动适配` 或 `1–5 列`。
- **通勤与多任务利器**：内置「听视频」后台省电纯音频播放（附通知栏媒体控制），以及可自由拖拽、自动吸边的悬浮小窗播放。

### BiliRust HD（平板 / 大屏版）
- **真正为大屏而生的布局**：左侧精简导航栏（Navigation Rail）搭配无边框多列网格卡片，充分利用横向视野；同样支持长按侧栏或标题按分区自定义列数。
- **横竖屏双形态播放页**：横屏采用「左侧视频 + 右侧评论/简介」双栏结构，边看视频边刷热评；竖屏自动切换为上下堆叠布局。
- **外接键盘效率支持**：支持空格暂停/播放、方向键快进快退与调音量、倍速快捷键、静音、全屏切换等桌面级操作。

### BiliRust TV（电视 / 电视盒子版）
- **客厅影院沉浸视觉**：默认护眼深色主题，顶部浮空玻璃导航栏搭配全宽动态横幅与横向卡片泳道，夜间观影舒适不刺眼。
- **遥控器与手柄全适配**：支持电视遥控器方向键、确认/菜单键，同时完整适配蓝牙/USB 游戏手柄（方向键、摇杆、L1/R1 切页、A/B/X/Y 快捷操作）。
- **跨端一键投屏**：在手机版或平板版播放视频时，点击「投屏」即可一键将视频与弹幕状态同步至客厅的 BiliRust TV。

---

## 共同核心体验

- **通透舒适的弹幕系统**：高可读性圆角双层描边、刷屏重复弹幕智能聚合提示、底部固定弹幕永久避让字幕区；支持调节弹幕字号、滚速、透明度与安全区占比，并在播放器内实时发送弹幕。
- **直觉手势与关怀模式**：完整支持左滑亮度、右滑音量、水平滑快进快退、左右长按临时慢/快倍速、双指缩放与 90° 磁吸旋转；首次进入自动展示分区手势图解，并提供屏幕防误触锁与「长辈 / 关怀模式」。
- **高颜值登录与无痕浏览**：支持密码/短信登录、二维码扫码登录与跨端授权电视登录；内置一键**无痕浏览**，开启后不记录观看历史、不影响日常推荐偏好。
- **全尺寸屏幕兼容**：覆盖 `280dp` 极窄分屏/小屏、异形屏/大圆角屏、折叠屏、平板，直至 `4K / 8K` 超大屏电视。

---

## 合规与开源协议

本项目严格遵守开源社区规范，所有视频清晰度与音轨权限均严格遵循当前登录账号自身合法权益，不包含任何绕过付费限制的功能。  
基于 [GNU General Public License v3.0 or later (GPL-3.0-or-later)](LICENSE) 开源。
