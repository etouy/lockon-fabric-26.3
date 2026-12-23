# Lock On 1.0.1 — Minecraft 26.3 / Fabric 非官方移植（LockOnly 特供分支）

> **本分支 = LockOnly 特供版（v1.0.4-lockonly）**：只保留「循环锁敌 + 寻怪靠近 + 保持身位 + 1 格地形处理 + HUD 提示」，**完全移除自动攻击**（不调用 `gameMode.attack`，不发送 `ServerboundAttackPacket` / `ServerboundPunchPacket`）。攻击由你按住鼠标左键手动完成，适用于不允许自动攻击的服务器。
>
> 对比：`main` 分支的 v1.0.4 是带自动攻击的完整版，Release 仍保留在仓库里；本分支使用单独的版本号、单独的 Release 标签与 Artifact 名称（LockOn-26.3-LockOnly），不会混淆。
>
> 另外本分支把目标筛选顺序优化为「先做低成本筛选，再对候选怪做视线射线检测」，循环检测开销更低。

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

## 1.0.3+26.3：自动循环锁敌 + 被动走位（刷怪向）

新增按键 **R**（默认，可在控制里改）：`key.lockon.auto_kite`「自动走位（循环锁敌+保持身位）」。

- **开启**：若当前没有锁定目标，自动锁定搜索范围内（沿用 Cloth Config 的 `range`）最近的合法怪；已有锁定则直接接管走位
- **循环锁敌**：目标死亡、超出距离自动解除后，自动重新锁定最近的合法怪；每 10 tick 检查一次是否有明显更近（滞回 1.0 格）的目标并切换
- **被动拉扯**：不主动追怪；距离偏远时原地等待怪物靠近
  - 身位目标 = 近战有效攻击距离 − 安全余量 0.5 格。
  - 有效距离取自主手物品 `DataComponents.ATTACK_RANGE` 的 `effectiveMaxRange`，无组件时用 `AttackRange.defaultFor(player)`（实体交互距离属性）
  - 距离 = 玩家眼睛到目标 AABB 的最近距离（与原版 `AttackRange` 口径一致）
  - 太近（< 目标 − 0.25）→ 后退拉开
  - 距离带内（±0.25）→ 左右横向环绕保持身位
  - 后退/环绕遇到 `horizontalCollision` 且在地面时 → 跳一下（越一格），环绕时同时反向
- **输入方式**：`KeyboardInputMixin` 在 26.3 的 `KeyboardInput.tick()` 末尾把 `keyPresses` 与 `moveVector` 替换为控制器生成的按键状态（WASD/跳跃），仍走原版物理与 `ServerboundPlayerInputPacket`，纯客户端
- **暂停/结束**：打开任何界面（`gui.screen() != null`）或乘坐载具时暂停自动输入；按 R 关闭 / 按 G 手动解锁都会停止走位并解除锁定；断开连接时自动关闭模式
- 攻击仍交给 Auto Attack 模组（按住左键），本模组只负责锁定、视角、站位与走位
- 不做寻路、不追怪、不主动靠近超出距离的目标；卡在无法通过的障碍前时只会原地跳/换向

相关代码：`LockOnAutoKite.java`、`KeyboardInputMixin.java`、`ClientInputAccessor.java`、`LockOnHandler.java`。

## 1.0.4+26.3：自动战斗脚本（寻怪 + 自动攻击 + 1 格地形 + 开启提示）

按实测反馈重做自动模式，默认由 **R** 键开关（`key.lockon.auto_kite`）：

- **自动寻怪**：搜索范围内有目标就锁定最近的并**主动走过去**（不再是纯被动）；过程中每 10 tick 用滞回切换更近目标；目标死亡/离队后自动重锁下一个最近的怪
- **自动近战攻击**：不再依赖 AutoAttack 按住左键。满足以下条件时由本模组直接调用 `client.gameMode.attack(...)`：
  - 目标存活、可攻击、非自己、主手物品可用（`isItemEnabled`）
  - `!cannotAttackWithItem(stack, 0)` 且 `getAttackStrengthScale(0.0F) >= 1.0F`（满蓄力，和原 AutoAttack 节奏一致）
  - 未使用物品、非旁观、手不忙、有视线；`AttackRange.isInRange(player, targetAABB, 0.0)`（26.3 官方判定）
  - 攻击后补 `player.swing(MAIN_HAND, stack.getAttackAnimation(), false)` + `ServerboundPunchPacket`
  - 只处理近战主手攻击（弓弩等远程不处理）
- **身位 + 一格地形**：
  - 目标在攻击距离外 → 按 W 自动靠近；目标太近 → 后退；距离带内（±0.25）→ 横向环绕
  - 走位中一旦 `player.horizontalCollision && player.onGround()` → 跳跃（翻上 1 格台阶/矮障碍）
  - 持续被挡 → 自动侧移绕行，并每 20 tick 换一次环绕方向；不会原地卡死
  - 距离仍按 26.3 `AttackRange` 有效近战距离 − 0.5 格安全余量计算
- **开启提示**：
  - 切换时在动作栏显示 `Auto Fight: ON/OFF`（中文：自动战斗：开启/关闭）
  - 开启期间屏幕左上角常驻 HUD：「自动战斗：开启（按 R 关闭）」半透明黑底 + 黄色文字
- **结束**：R 再次关闭 / G 手动解锁 → 停止走位与攻击并解除锁定；打开 GUI 或上载具时暂停输入与攻击；断线时自动关闭
- 攻击与移动均为纯客户端逻辑，走原版移动/攻击包；不再需要借助 AutoAttack 模组按住左键

> 注意：模块名仍叫 Auto Kite，但功能已扩展为完整自动战斗模式；常量（安全余量 0.5、死区 0.25、换向间隔等）在 `LockOnAutoKite.java` 顶部可直接调。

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
- GitHub Actions 云端构建通过：run `51050310278`（1.0.1 基础移植）、run `51062807625`（1.0.2 黄色指示器）。
- 尚未在游戏内实测；如果锁定视角、切换目标或配置界面有异常，请把 `logs/latest.log` 或 crash-report 发出来。
