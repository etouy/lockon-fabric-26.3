# Lock On 1.0.1 — Minecraft 26.3 / Fabric 非官方移植

原项目：[Maxmani/lock-on](https://github.com/Maxmani/lock-on)（已归档，MIT 协议，作者 Maxmani / Tfarcenim）。
本仓库是基于其 1.20.x 分支源码的 26.3 Fabric 移植版，锁定逻辑与配置项保持不变。

## 目标环境

| 项目 | 版本 |
| --- | --- |
| Minecraft | 26.3 |
| Fabric Loader | >= 0.20.1 |
| Fabric API | 0.170.0+26.3 |
| Cloth Config | >= 26.3.161（mod id 为 `cloth-config`） |
| ModMenu | 21.0.3（可选，提供配置界面入口） |
| Java | 25 |
| Gradle | 9.9.4 |
| Fabric Loom | 1.20.2 |

## 26.3 适配内容

1. **构建链**：Minecraft 26.x 官方未混淆，Loom 去掉 mappings/intermediary；Java 21 → 25；Gradle 9.9.4。
2. **按键 API**：
   - `InputConstants.Type.KEYSYM` 与 `org.lwjgl.glfw.GLFW` 常量已不存在，改用 `InputConstants.Type.KEYBOARD` + 官方 SDL scancode，通过 `InputConstants.getKey("key.keyboard.g"/"key.keyboard.v").getValue()` 取得默认键（G / V）。
   - `KeyMapping` 分类由字符串改为 `KeyMapping.Category.register(Identifier.fromNamespaceAndPath("lockon", "main"))`，语言键为 `key.category.lockon.main`。
   - Fabric 的 `KeyBindingHelper` 由 `KeyMappingHelper`（`fabric-key-mapping-api-v1 2.1.3`）取代。
3. **鼠标转向 Mixin**：26.3 的 `MouseHandler.turnPlayer()` 变为 `turnPlayer(double)`；注入点仍在 `LocalPlayer.turn(DD)V` 调用前，取消原版鼠标转向后由 `LockOnHandler.handleKeyPress()` 将视角转向目标。旧版 `LocalCapture` 捕获的局部变量在 26.3 已无必要，已移除。
4. **Cloth Config 26.3**：配置界面工厂从 `AutoConfig.getConfigScreen(...)` 移到 `AutoConfigClient.getConfigScreen(...)`；依赖的 mod id 从旧版的 `cloth-config2` 改为 `cloth-config`。
5. **保留逻辑**：`Interaction#getHeight` 的 invoker mixin 仍有效；目标筛选（Enemy / Interaction、视线检测、不可见过滤、按范围与锁定状态轮换目标）、退出条件（距离 > range*2、目标死亡、断开连接）与原版一致。
6. 新增 `zh_cn.json` 中文本地化，并补充 `key.category.lockon.main` 语言键。

## 1.0.2+26.3：恢复黄色锁定指示器

原版 Fabric 移植（Maxmani/lock-on 1.20.x）完全没有渲染代码，所以锁定时看不到原版 Forge/NeoForge LockOn（Tfarcenim/LockOn）那个黄色提示。1.0.2 补上了：

- 锁定时在目标实体上方绘制一个**旋转的黄色四角星**（颜色 `#FFFF00`，与原版默认 `#FFFFFF00` 一致）
- 通过 Fabric `LevelRenderEvents.COLLECT_SUBMITS` + `SubmitNodeCollector.submitCustomGeometry` + `RenderTypes.debugTriangleFan()` 提交（26.3 新渲染管线），顶点为 POSITION_COLOR、三角形扇
- 位置跟随目标插值位置 + `getBbHeight()`，用 `CameraRenderState.orientation` 做 billboard，绕屏幕法线按原版速度旋转
- 相关代码：`LockOnRenderer.java`；`LockOnHandler` 暴露 `isLockedOn()/getTargeted()` 只读访问器

## 构建

```bash
./gradlew build
```

GitHub Actions 工作流位于 `.github/workflows/build.yml`（push / PR / 手动触发），产物在 `build/libs/`，Artifact 名为 `LockOn-26.3`。

> 构建说明：`build.gradle` 里把 `me.shedaniel*` 与 `com.terraformersmc` 从 Maven Central 排除并指向官方仓库，避免 GitHub Actions 共享出口 IP 对 Central 的 429 限流。Cloud build 已验证通过：run `51050310278`。

## 安装

把以下 jar 放入 `mods/`：

- `lockon-fabric-1.0.1+26.3.jar`
- `cloth-config-fabric-26.3.161.jar`（必需依赖）
- Fabric API `0.170.0+26.3`
- ModMenu `21.0.3`（可选）

## 验证记录

- 使用 JDK 25 `javac` 对照官方 Minecraft 26.3 客户端类、Fabric Loader 0.20.1、Fabric API 0.170.0+26.3、Cloth Config 26.3.161、ModMenu 21.0.3 编译，**0 错误**。
- 已用 `javap` 核对关键字节码：`MouseHandlerMixin` 的注入目标为 `turnPlayer` + `LocalPlayer.turn(DD)V`，`InteractionInvoker` 指向 `Interaction.getHeight`。
- 尚未在游戏内实测；如果锁定视角、切换目标或配置界面有异常，请把 `logs/latest.log` 或 crash-report 发出来。
