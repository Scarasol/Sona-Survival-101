# 原 handler 身份：Forge 47.3.0 实验执行记录

2026-12-10 开始执行，机器日志跨至 12-11。基线 `bde5b72`，分支 `codex/rot-handler-identity`。没有提交、推送、改 Gradle 配置、创建依赖仓库或修改生产源码；保留用户原来的迷彩测试改动。结论：**单普通 mod JAR 的现有发布合同下未找到适用的通用正式入口；独立早期服务 JAR + 普通 Sona JAR 的实验已实际跑通，包括完整真实 ToolBelt，并以原物品 handler 实例登记作通用新增 hook 门槛。不能据此批准对现有单 JAR 发布件取消包装。**

## 装载链证据

- 实际依赖 `coremods-5.1.6.jar`、`modlauncher-10.0.9.jar`、`fmlloader-1.20.1-47.3.0.jar`，路径来自 `build/classpath/runGameTestServer_minecraftClasspath.txt`。`CoreMod.buildCore` 将 `CLASS` 的 `names` 函数返回值转换为 `Map.values()` 的具体名称集合。`TransformStore.needsTransforming` 使用 `Set.contains`，非模式匹配或类型检查。
- [Coremod 实际引擎探针](HandlerIdentityCoremodProbe.java) 通过本机 `CoreModProvider` 运行 JS，返回 `[com.example.*, net.minecraftforge.items.ItemStackHandler]`，通配符原样保留；Forge 的 `ClassFilter` 拒绝 `FMLLoader`、`Files`、`JarFile`、`ClassLoader`。`ASMAPI.loadData/loadFile` 读取自己的 mod 资源且只允许初始化时调用。未尝试绕过过滤。[运行日志](../../build/rot-validation/handler-identity-coremod-probe.log)。
- `LaunchPluginHandler` 的 `ServiceLoader` 在 BOOT 层查找 `ILaunchPluginService`，普通 GAME 层 mod 注册服务文件不等于有全类观察点。`ModDirTransformerDiscoverer` 实际只早期发现 `ITransformationService`、`IModLocator`、`IDependencyLocator`，而 `ModsFolderLocator` 排除这些路径。把早期 service 文件直接塞进 Sona 原 JAR 不能视作同一个普通 mod 仍被发现。这里采用独立 JAR；不使用反射劫持启动器或替换 classloader。
- 实际使用 `ITransformationService.transformers()`，启动时读取已经完成的 `FMLLoader.getLoadingModList().getModFiles()` 与 `getScanResult().getClasses()`，以父类、接口图递归确定 `IItemHandler` 类型，再向 ModLauncher 注册具体类名。没有按目标模组 ID 分类，也没有单独扫描未知 mod 的文件路径。没有改写或重命名原方法，没有代理对象、`@Redirect` 或特定 mod 兼容分支。

## 可复现的实验实现

- [独立早期服务完整 Java 源码](HandlerIdentityTransformationProbe.java)。
- [最终八文件补丁](HandlerIdentityExperiment.patch)：对基线源码及 GameTest 的可重建差异；正向与反向 `git apply --check --ignore-space-change` 都通过。实验补丁不自动进入生产编译。
- [完整 ToolBelt 原生路径探针](ToolBeltIdentityProbe.java)。
- 快照 `build/rot-validation/handler-identity-experiment`，实际运行目录 `build/rot-validation/handler-identity-run`。两个目录各自仅承担快照/输出职责，历史依赖和运行配置继续使用；未新建 Gradle 仓库。服务 JAR 不属于正常 Sona 构建产物。

实验首先撤掉 `ItemStackMixin.getCapability` 包装逻辑，最终改为仅标记原 optional 的查询入口（下一节）；Forge 原 `LazyOptional`、原 handler 均不替换，原 optional 的主动失效就是提供方失效（不再有派生视图隔离）。四种标准方法原地插入观察点；标准 Forge `ItemStackHandler` 以及现有 `InvWrapper`、`SidedInvWrapper`、Sophisticated Core `InventoryHandler` 插入观察点不重复注入。现有非标准重载、NBT 同步 hook 不动。标准 generic `insertItem` 使用和原包装器一样的全 handler 槽范围，并在正常 `ARETURN` / catch-all 异常退出关闭 frame，沿用现有来源去重、余量与实际增长约束、服务器线程和模拟 guard。纯写和提取继续与既有 Window/读探针语义一致；提取模拟无借贷记账。

首轮全局方法观察使真实 Quark 的 `InventoryIIH` 转发读取额外登记一个空槽来源，破坏已确认别名，导致六个真实菜单/NBT 用例失败。第二轮通过通用且严格的字节码形状 `ALOAD 0, GETFIELD, ILOAD 1, INVOKEINTERFACE getStackInSlot, ARETURN`（准确 handler 接口方法签名、无异常处理）识别纯转发读取：其内层 handler 的已观察读取仍登记实际位置，不再额外登记这个没有独立存储的转发读取。非此精确形状的读取仍观察。此处不是按 Quark 类名放行。实验保留 `RotItemHandlerWrapper` 的显式用例与 Sophisticated Backpacks **方块** capability 包装；这项独立入口与物品身份问题不同，不能把此残留包装称为物品 capability 回退。

实验中额外向 `RotTransactions` 注入只读安装标记；`SonaMod` 初始化验证该标记，不存在则抛出明确错误，禁止双 JAR 实验缺失早期服务时静默丢观察。该标记只验证服务实际激活，不等于证明每个可能实现都成功观察。

### 最终实例登记门槛

初轮全类观察验证完毕后，追加原 handler 身份登记门槛。`ItemStackMixin` 在非空 `ITEM_HANDLER` 查询时只调用原 optional 新增 duck 接口 `IRotItemHandlerOptional.sona$markItemHandler()`；返回仍是 `super.getCapability()` 的原引用。没有 `LazyOptional.lazyMap` 视图，没有强制 `resolve()/ifPresent`、监听器或失效逻辑替换。

`LazyOptionalMixin` 针对本机 Forge 47.3.0 私有字段合同：在其原有 `lock` 中标记，若 `resolved != null` 直接登记已存在的值，不调用供应器；若尚未求值，`getValue` 的正常返回钩子仅在 marked + valid + result 是 `IItemHandler` 时登记。因此提前解析、重复查询、无效/未解析 optional、非物品解析都不需要改变原提供方生命周期。登记一旦建立，以原 handler 对象仍存活为期限；invalidated optional 不撤销其他已返回的同一对象，也不阻止 handler GC。`RotHandlerObservation` 使用弱引用、`System.identityHashCode`、引用同一比较和 `ReferenceQueue` 清除，不用 handler 的 `equals/hashCode`，全局表不强引用任何 handler。暂存失效白名单记录的对象只有 WeakReference 本身，并在下次操作时清理。

新增 ASM 方法入口先尝试 `RotHandlerObservation.enter(this)`。未登记的直接调用不启动新增事务或新增读写证据；既有 Forge/Sophisticated hooks 从未改门槛。已登记根方法内部同步调用的未登记 delegate 可以进入同一 scoped 观察（纯读取转发方法只传播 scope，不重复登记外层来源）；调用结束或异常均 `leave`，不永久登记 delegate，不把 scope 传播到其他线程。原有 `runInsert`/`runContainerInsert` 与 ASM 注入的 `beginHandlerInsert`/`endHandlerInsert` 现在共用 `HandlerInsert` 结算、异常清理和源去重逻辑，不留两份增长算法。

新增两条 GameTest：相等但不同身份的 `CustomHandler`，以及已查询外层 `CombinedInvWrapper/RangedWrapper` 包裹未登记 NBT 子 handler。前者证明非物品解析本身不登记；已求值 optional 的物品查询登记正确原对象；四种方法的原生异常之后无 scope 污染，未登记对象原生 merge 保留 `12 @ 80`、注册对象才得到 `12 @ 70`。后者证明嵌套 merge 得到 `12 @ 70`，子对象未被永久登记，离开外层后独立直接插入为原生 `14 @ 70`。之前的具体 cast、原 optional 身份、惰性和失效断言仍保留。未进行强制 GC/性能压力实验；弱引用结构和异常路径通过源码及上述行为验证，不能把它视为测过整个整包的泄漏风险。

## 实际验证

| 测试 | 结果 | 证据 |
|---|---|---|
| 原 Forge Coremod names/沙箱探针 | 通过 | [日志](../../build/rot-validation/handler-identity-coremod-probe.log) |
| JUnit（实验快照） | 28/28 | [日志](../../build/rot-validation/handler-identity-run/junit.log) |
| 早期服务首次真实加载、初始观察 | 138/144，6 required 失败 | [日志](../../build/rot-validation/handler-identity-run/gametest-first.log) |
| 严格转发读去重、早期服务在开发 classpath | 144/144 | [日志](../../build/rot-validation/handler-identity-run/gametest-green.log) |
| 有 marker guard 的实验 Sona，缺少早期服务 | 初始化失败，无 GameTest 完成标记 | [日志](../../build/rot-validation/handler-identity-run/gametest-missing-service.log) |
| 早期服务放物理 `mods` 目录，Sona 展开类 | 144/144 | [日志](../../build/rot-validation/handler-identity-run/gametest.log) |
| 两个实际 JAR 均在物理 `mods` 目录；取消 `MOD_CLASSES` | 144/144 | [日志](../../build/rot-validation/handler-identity-run/gametest-packaged.log) |
| 上述实际双 JAR、完整映射 ToolBelt、NBT 替身加强及额外真实 ToolBelt 探针 | **145/145** | [日志](../../build/rot-validation/handler-identity-run/gametest-toolbelt.log) |
| 追加弱身份登记和嵌套 scope、统一结算后的初次完整打包回归 | **147/147** | [日志](../../build/rot-validation/handler-identity-run/gametest-gated.log) |
| 最终弱引用相等比较、四方法异常退出、共用 Throwable 清理后的完整打包回归 | **147/147** | [日志](../../build/rot-validation/handler-identity-run/gametest-gated-final.log) |
| 实例门槛最终 JUnit | **28/28** | [日志](../../build/rot-validation/handler-identity-run/junit-gated-final.log) |
| 最终带实例门槛的打包 JAR 缺失早期服务 | 初始化明确失败，无 GameTest 完成标记，Forge 启动进程仍返回 0 | [日志](../../build/rot-validation/handler-identity-run/gametest-gated-missing-service.log) |

原 144 是当前完整 GameTest 集合（历史测试集包含用户迷彩新增用例），未削减失败测试。更新此前预期包装器身份的断言为原对象/optional 身份；纯自定义 handler 新增原生异常后再次有效插入，另外将其存储改为 serializable NBT。测试保留具体强转、模拟、独立 sided optionals、失效及嵌套 Combined/Ranged 的一次原生 mutation + 一次 correction。实际 Quark 直接插入仍保持自身原生替换语义，6 条菜单/NBT 回归均通过；真实 Quark、Sophisticated、Traveler's Backpacks、炉类和历史 ZombieKit 包装回归继续通过。首次没有 ToolBelt 的环境扫描 25,540 类/86 个目标；初版带 ToolBelt 扫描 25,647 类/88 个目标，共打印 113 条实际加载后的方法变换记录。最终实例门槛版本扫描 25,651 类/88 目标，实际加载打印 114 条方法变换记录；增加的纯转发读取 hook 只传播 scoped 观察，不重复登记外层来源。

### 完整真实 ToolBelt 1.20.03

官方 CurseForge 文件 `7906260`，原始 `ToolBelt-1.20.1-1.20.03.jar` SHA-256 `9C1B8C52D848055D7A4C60989F5B36247431C11D84A2E2975BB1CCFCA2663030`。使用缓存 ForgeAutoRenamingTool 1.0.6 和既有 `build/createSrgToMcp/output.srg` 重新映射**整个**发布 JAR，映射副本 SHA-256 `2047B413E3E25F4D5E8A31572CA6A3F27163B557DD810C99663D3C60D75BC84A`。[映射日志](../../build/rot-validation/handler-identity-run/toolbelt-remap.log)，[发布类映射后的 javap](../../build/rot-validation/handler-identity-run/toolbelt-mapped-javap.log)。

实际加载 ToolBelt mod，不是提取类或模拟实现。日志中的 `SONA TRANSFORMED ...ToolBeltInventory` 列出四个标准签名。探针取真正注册的 belt item 和其原 capability，查询结果同一真实具体对象并执行真实 `inventoryTick()`（内部 `BeltExtensionContainer` 的 `checkcast`）。真实 `BeltContainer` 通过 `instanceof` 分支读到原腰带的 5 槽，而不是 fallback 新腰带的默认 2 槽。考虑 ToolBelt 原生配置默认拒绝普通可堆叠食物，测试只临时在真实 `ConfigData.whiteList` 中增加苹果，finally 恢复原引用，未修改 handler 程序或生产配置。实际模拟插入、提取保持 stored NBT 不变；真实 `10 @ 80 + 2 @ 20 -> 12 @ 70`，整个腰带保存并重新反序列化后的 capability 同样读取 `12 @ 70`，真实提取 `4 @ 70` 后剩余 `8 @ 70`；最后再次调用真实 inventoryTick。此证据是用户关切的真正强转与持久化路径，但不是用户完整安装包、客户端显示或 GUI 交互复现。

Goety/ToolBelt 查找现有 `D:/Library/.gradle/caches/forge_gradle/deobf_dependencies/curse/maven`、`run/mods`、`run-rot-tests/mods` 时原先均没有 JAR。Goety 2.5.61.0 历史发布类探针在 11-29 已实际通过，历史 JAR 已按日志移除；本轮未重新执行它，也未运行用户报错中的 Goety 2.5.61.1、Goety Ladder 1.2.3-fix、Goetic Legacy 0.6.2fix1。不能由 ToolBelt 或历史 Goety .0 钩子成功推断 addon 是 .1 崩溃根因。

### 生产适用边界

验证的是 **Forge 47.3.0 的 userdev 装载链，真实普通 JAR 和实际 mods 目录的早期独立服务发现**，不是发布 SRG/reobf 构建或终端玩家客户端装载。没有运行 `gradlew jar/reobfJar`，没有新发布产物、GitHub 推送或生产安装说明。现代 Forge 类加载转换顺序、第三方已有 Mixin 的组合不保证所有安装环境一致。

覆盖的是该次 Forge 扫描结果中能沿类/接口关系识别的 handler 标准方法本体；不保证运行时动态生成的代理/hidden class、未知自定义 classloader、扫描数据中缺父类/接口的库类、由其他变换器在运行期间增添的接口或方法、JNI native 实现、继承自未实现接口的普通基类等。精确转发读省略外层观察依赖内层本体已经覆盖；这些边界未经验证时不能宣称任意 handler 全覆盖。没有对该版运行时扫描时间或生产大整包变换成本进行基准测试。

因此保留为明确选择的双 JAR 实验。若将来正式发布，需确认 deployment（第二个早期服务 JAR）、缩小/明确可支持 handler 范围、增强缺覆盖检测，验证 SRG 客户端和整包。**本轮生产源码仍为 `bde5b72` 的选择性包装实现，不应声称已经修复发布版。** 初版无实例门槛的 145/145 源码补丁、服务源码和两个实验 JAR 另外留存于 `build/rot-validation/handler-identity-run/*-unfiltered.*`，仅作历史证据，不是推荐部署。

## 重建步骤

从工作区根目录运行。以下使用新逻辑标签防止覆盖原证据，仍复用现有 Forge/MCP 依赖和历史运行模板。

```powershell
$snapshot = 'handler-identity-repro-source'
$label = 'handler-identity-repro-run'
$r = "build/rot-validation/$snapshot"
if (Test-Path -LiteralPath $r) { throw "Refusing to overwrite $r" }
New-Item -ItemType Directory -Path $r | Out-Null
Copy-Item -LiteralPath src/main,src/gametest,src/test -Destination $r -Recurse
git apply --check --ignore-space-change -p2 --directory=$r docs/rot-audit/HandlerIdentityExperiment.patch
if ($LASTEXITCODE) { throw 'Experiment patch does not apply' }
git apply --ignore-space-change -p2 --directory=$r docs/rot-audit/HandlerIdentityExperiment.patch
if ($LASTEXITCODE) { throw 'Experiment patch failed' }

$cp = (Get-Content build/classpath/runGameTestServer_minecraftClasspath.txt) -join ';'
$jdk = 'C:/Program Files/Java/jdk-17.0.18+8/bin'
& "$jdk/javac.exe" -proc:none -cp $cp -d $r docs/rot-audit/HandlerIdentityTransformationProbe.java
if ($LASTEXITCODE) { throw 'Service compilation failed' }
New-Item -ItemType Directory -Path "$r/META-INF/services" -Force | Out-Null
'sonaexperiment.HandlerIdentityTransformationProbe' |
    Set-Content -LiteralPath "$r/META-INF/services/cpw.mods.modlauncher.api.ITransformationService" -Encoding ascii
& "$jdk/jar.exe" cf "$r/handler-identity-service.jar" -C $r sonaexperiment -C $r META-INF/services
if ($LASTEXITCODE) { throw 'Service packaging failed' }

& ./docs/rot-audit/RunRotValidation.ps1 -Production Current `
    -ProductionSnapshot $snapshot -TestSnapshot $snapshot -Label $label `
    -Action All -RuntimeSnapshot runtime-source -IsolatePillagers `
    -AdditionalRuntimeMod @('./build/vacuum-rot-20261129/zombiekit-2.1.8-mapped-vacuum-only.jar', "$r/handler-identity-service.jar")
if ($LASTEXITCODE) { throw 'Validation failed' }
```

若验证实际文件部署，后续使用同一运行输出目录。`run/mods` 初始是指向现有空运行模板的 Junction；只在确认链接位置及目标目录为空后，将这个链接移名留档并在其原位置创建真实目录，绝不改共享运行模板：

```powershell
$o = (Resolve-Path "build/rot-validation/$label").Path.Replace('\','/')
$r = (Resolve-Path $r).Path.Replace('\','/')
$link = Get-Item -LiteralPath "$o/run/mods"
if ($link.LinkType -ne 'Junction' -or $link.FullName.Replace('\','/') -ne "$o/run/mods" -or
    @(Get-ChildItem -LiteralPath $link.FullName).Count -ne 0) {
    throw 'Unexpected mod template; do not modify'
}
Move-Item -LiteralPath $link.FullName -Destination "$o/run/mods-original-link"
New-Item -ItemType Directory -Path "$o/run/mods" | Out-Null
Copy-Item -LiteralPath "$r/handler-identity-service.jar" -Destination "$o/run/mods"

# This run writes the exact launcher argfile without the early service on the classpath.
& ./docs/rot-audit/RunRotValidation.ps1 -Production Current `
    -ProductionSnapshot $snapshot -TestSnapshot $snapshot -Label $label `
    -Action GameTest -RuntimeSnapshot runtime-source -IsolatePillagers -ReuseCompile `
    -AdditionalRuntimeMod './build/vacuum-rot-20261129/zombiekit-2.1.8-mapped-vacuum-only.jar'
if ($LASTEXITCODE) { throw 'Physical module discovery failed' }
```

完整 ToolBelt 额外探针：

```powershell
$release = "$r/ToolBelt-1.20.1-1.20.03.jar"
curl.exe --fail --location --max-time 90 --output $release `
    'https://edge.forgecdn.net/files/7906/260/ToolBelt-1.20.1-1.20.03.jar'
if ($LASTEXITCODE -or (Get-FileHash -LiteralPath $release).Hash -ne
    '9C1B8C52D848055D7A4C60989F5B36247431C11D84A2E2975BB1CCFCA2663030') {
    throw 'Unexpected ToolBelt release bytes'
}
$fart = 'D:/Library/.gradle/caches/forge_gradle/maven_downloader/net/minecraftforge/ForgeAutoRenamingTool/1.0.6/ForgeAutoRenamingTool-1.0.6-all.jar'
$forgeSrg = 'D:/Library/.gradle/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.3.0/forge-1.20.1-47.3.0-srg.jar'
& "$jdk/java.exe" -XX:-UsePerfData "-Djava.io.tmpdir=$o/tmp" "-Duser.home=$o/home" `
    -jar $fart --input $release --output "$o/run/mods/ToolBelt-mapped.jar" `
    --names ./build/createSrgToMcp/output.srg --lib $forgeSrg --threads 2
if ($LASTEXITCODE) { throw 'ToolBelt remapping failed' }
& "$jdk/javac.exe" -proc:none -cp "$o/main;$cp" -d "$o/gametest" docs/rot-audit/ToolBeltIdentityProbe.java
if ($LASTEXITCODE) { throw 'ToolBelt probe compilation failed' }
& "$jdk/jar.exe" cf "$o/run/mods/sona-handler-experiment.jar" `
    -C "$o/resources" . -C "$o/main" . -C "$o/gametest" . -C "$r/gametest/resources" .
if ($LASTEXITCODE) { throw 'Mapped Sona packaging failed' }

$env:MOD_CLASSES = ''
$env:MCP_MAPPINGS = 'official_1.20.1'
$env:TEMP = "$o/tmp"; $env:TMP = "$o/tmp"
$env:HOME = "$o/home"; $env:USERPROFILE = "$o/home"
$env:LOCALAPPDATA = "$o/home/AppData/Local"; $env:APPDATA = "$o/home/AppData/Roaming"
$env:JAVA_TOOL_OPTIONS = "-XX:-UsePerfData -Dfile.encoding=UTF-8 -Djava.io.tmpdir=`"$o/tmp`" -Duser.home=`"$o/home`" -Dio.netty.tmpdir=`"$o/tmp`" -Djna.tmpdir=`"$o/tmp`""
Push-Location "$o/run"
try {
    & "$jdk/java.exe" "@$o/gametest.args" *> "$o/gametest-toolbelt.log"
    $code = $LASTEXITCODE
} finally { Pop-Location }
if ($code -ne 0 -or !(Select-String -Path "$o/gametest-toolbelt.log" -Pattern 'All 147 required tests passed')) {
    throw 'Packaged ToolBelt regression failed'
}
```

实际初版没有 ToolBelt 额外探针时为 144 用例；最终实例门槛版本为 146，最后一次打包加入真实 ToolBelt 探针后为 147。删除或移开独立 service JAR 后用同一启动命令可复核安装标记的明确失败，但不要将这个失败当作可用部署。
