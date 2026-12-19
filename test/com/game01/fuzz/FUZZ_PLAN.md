# Fuzz Testing 規劃

本文件記錄對多人連線訊息處理做 fuzz testing 的規劃。目前只完成 server 端 harness,並只在 regression 模式下驗證過能執行,尚未跑過 fuzzing 模式;文中所有疑似問題都是待驗證的假設。

## 1. 出發點:被干擾的訊息

參考 Barton Miller 1988 年的實驗起源(https://pages.cs.wisc.edu/~bart/fuzz/Foreword1.html):雷雨夜透過撥接線路下指令,線路雜訊把輸入弄亂,導致 Unix 工具當掉。之後的實驗把隨機輸入餵給程式,**只看程式會不會 crash 或 hang**,不管功能是否正確。

這是 fuzz 跟一般測試的主要區別:

| | 一般測試 | 本規劃的 fuzz |
|---|---|---|
| 輸入 | 依規則設計的案例 | 正常訊息被干擾後的結果 |
| 判斷標準 | 「依規則應該得到 X」(需要 spec) | 不能當掉、不能卡住、不能因壞訊息改變狀態(不需要逐條 spec) |

本規劃的問題是:**多人遊戲的訊息在傳遞過程中被干擾後,收到的一方會不會出事?**

## 2. 威脅模型

WebSocket 跑在 TCP 上,TCP 有 checksum,真正的線路雜訊基本上到不了應用程式。所以「雜訊」在這裡代表以下三種來源:

| 來源 | 能影響的方向 | 說明 |
|---|---|---|
| 有 bug 的 client | Client → Server | 送出格式錯誤的訊息 |
| 惡意 client | Client → Server | 刻意構造訊息;server 會把座標訊息原封不動轉發給對手 |
| MITM(連線沒加 TLS) | 雙向 | 唯一能直接竄改 server 發出的 `START`、`ALL_REACHED` |

因為 server 會轉發座標訊息,惡意 client 實際上能把大部分內容送到對手那邊,MITM 額外多出的能力有限。

雜訊模型是用來**產生輸入**的思考方式;不代表真實環境會發生線路雜訊。

## 3. 協定與時序

從 `TestServer.onMessage`、`GameSceneControllerMulti`、`RoleSelectController` 歸納:

```
Client A            Server            Client B
   |--- {sender,role} -->|                  |     階段 1:選角
   |                     |<-- {sender,role}-|
   |<------- START ------|------ START ---->|
   |============ fuzz 起點(第一個目標) ======|
   |--- {sender,x,y} --->|--- {sender,x,y}->|     階段 2:遊戲中
   |--- SWAP_POS ------->|--- SWAP_POS ---->|
   |--- REACH_END ------>|                  |
   |                     |<--- REACH_END ---|
   |<-- ALL_REACHED -----|-- ALL_REACHED -->|     階段 3:結束
```

| 訊息 | 方向 | Server 處理 | Client 處理 |
|---|---|---|---|
| `{sender, role}` | C→S→C | 記錄選角並轉發;人數到 `maxPlayers` 發 `START` | 選角畫面解析對方角色 |
| `START`(純字串) | S→C | — | 選角畫面完全相等比對,切到遊戲畫面 |
| `{sender, x, y}` | C→S→C | 檢查欄位存在後原封轉發 | 遊戲畫面用 Gson 解析,更新對手位置 |
| `{type:SWAP_POS}` | C→S→C | 原封轉發 | 字串 `contains` 比對,交換位置 |
| `{type:REACH_END, sender}` | C→S | 記錄到達;人數到 `maxPlayers` 發 `ALL_REACHED` 並清空 | — |
| `{type:ALL_REACHED}` | S→C | — | 字串 `contains` 比對,切到結束畫面 |

## 4. 切分方式:先選時間點,再看誰在聽

不按訊息類型切分。原因:

- 真實的攻擊或 bug 是「在某個狀態下收到壞訊息」
- 被干擾的訊息會**跨類型**(座標訊息被改壞後可能看起來像 `REACH_END`);按類型切分會把這種情況排除掉
- 有些問題只跟狀態有關(見第 7 節 H3)

做法:

1. 從時序圖選一個時間點,harness 先送一段**正常前綴**把狀態帶到那裡
2. 列出那個時間點有哪些程式碼在接收訊息
3. 之後的輸入全部交給 fuzzer

### 第一個目標:雙方選完角色之後

**前綴**:兩則合法選角訊息 → server 發出 `START`

**這個時間點在接收訊息的程式**:

| 接收端 | 位置 | 備註 |
|---|---|---|
| Server | `TestServer.onMessage` | 有 catch-all |
| 遊戲畫面 listener | `GameSceneControllerMulti.setClient` 裡的 lambda | 主要觀察對象 |
| 選角畫面 listener(殘留) | `RoleSelectController.onServerMessage` | 註冊後沒有移除,遊戲中仍然會收到每則訊息 |

其他時間點(選角中、結束前)之後再考慮。

## 5. 輸入產生方式

採 **mutation-based**:提供幾則真實的正常訊息當種子(seed corpus),由 Jazzer 翻 bit、截斷、插入、拼接,模擬「被干擾的訊息」。

種子來源:

- **目前**:依 client 程式碼(`PosMsg`、`SwapMsg`、`EndMsg` 經 Gson 序列化的格式,sender 為 UUID)手寫,放在 `test-resources/com/game01/fuzz/ServerMessageFuzzTestInputs/gameStartedMessages/`。每個檔案一行一則訊息
- **之後**:實際跑一局遊戲,client 會印出「收到伺服器消息: ...」,用實際訊息取代或補充手寫種子

之後若 mutation 很難觸及某些路徑,再考慮加入結構化產生(例如用 `FuzzedDataProvider` 組欄位)。

## 6. 判斷標準(Oracle)

| 層級 | 標準 | 偵測方式 |
|---|---|---|
| O1(Miller 原版) | 不能有例外逃出處理流程、不能 hang | Jazzer 回報未捕捉例外與 timeout |
| O2(完整性) | 跟所有種子訊息都不同的壞訊息,不應觸發狀態轉換(結束遊戲、切換場景、交換位置) | harness 記錄處理結果並自行檢查 |
| O3(資源) | 狀態集合大小有上限(例如 `choices`、`arrivedClients`) | harness 每次處理後檢查 |

注意:server 的 `onMessage` 有 `catch (Exception)`,多數例外會被吃掉,所以只看 O1 幾乎找不到東西。O2、O3 需要 harness 能觀察到處理結果(見第 8 節)。

O2 的「壞訊息」怎麼界定還需要細化。例如一則 mutation 後仍是合法 JSON 的 `ALL_REACHED`,觸發結束畫面是正確行為;判斷依據應該是訊息內容,不是「是否經過 mutation」。

## 7. 待驗證假設

以下都是讀程式碼得到的推測,尚未實際觸發。

| 編號 | 假設 | 位置 | 對應 oracle |
|---|---|---|---|
| H1 | 用 `contains("\"type\":\"ALL_REACHED\"")` 判斷類型:任何包含這段字串的訊息(例如座標訊息的 sender 欄位)都會結束遊戲;反過來,`"type": "ALL_REACHED"`(冒號後有空格)的合法 JSON 不會被認出 | `GameSceneControllerMulti.java` 約 61、66 行 | O2 |
| H2 | try/catch 只包到 `Platform.runLater` 排程為止,lambda 在 FX thread 執行時拋出的例外不在保護範圍內 | `GameSceneControllerMulti.java` 約 78–83 行;`RoleSelectController.java` 約 70 行 | O1 |
| H3 | 選角畫面 listener 沒移除,遊戲中收到內容為 `START` 的訊息會再切一次場景並重新 `setupGame()` | `RoleSelectController.java` 約 25、71–78 行 | O2 |
| H4 | Gson 解析時可能接受 `NaN`/`Infinity`(非標準 JSON),`setX(NaN)` 不拋例外,但對手角色可能從畫面消失 | `GameSceneControllerMulti.java` 約 76–81 行 | O2 |
| H5 | `REACH_END` 不驗證 sender 是否對應實際連線;一個 client 送兩個不同 sender 就能觸發 `ALL_REACHED`。人數到 `maxPlayers` 後會清空,所以循序處理下不會無限累積 | `TestServer.java` 約 50–56 行 | O2 |

H5 屬於身分驗證設計問題,fuzz 能觸發但不一定是 fuzz 最適合的偵測方式;記錄下來,但不作為主要目標。

## 8. Harness 前置工作

### Server 端

這版 Java-WebSocket 要呼叫 `start()` 才會綁定 socket,所以可以:

- `new TestServer(0)` 但不呼叫 `start()`
- 寫一個子類別覆寫 `broadcast(String)`,把輸出收集起來給 oracle 檢查
- `onMessage` 的 `WebSocket conn` 參數目前沒被使用,可以傳 `null`
- `choices` 是 private,`arrivedClients` 是 package-private;O3 檢查需要讀到它們(放同一個 package,或加 getter)

這樣測的是**真的** server 程式,不需要像現有 harness 那樣複製一份 dispatch 邏輯。

### Client 端

兩個 listener 是寫在 controller 裡的 lambda,而且依賴 JavaFX(`Platform.runLater`、`SceneManager`、`ImageView`)。要 fuzz,需要先把「解析 + 決定動作」抽成不碰 UI 的 method,例如回傳「切到結束畫面 / 更新位置 (x, y) / 交換位置 / 忽略」。controller 再依結果執行 UI 動作。

這個重構的目的是可測性;抽出來的 method 若有修改狀態,就不是 pure function,文件與命名不要這樣稱呼。

## 9. 工具與執行

| 工具 | 版本 | 用途 |
|---|---|---|
| Jazzer(`jazzer-junit`) | 0.22.1 | coverage-guided fuzzer,透過 `@FuzzTest` 整合 JUnit 5 |
| JUnit 5 | 5.10.2 | 測試框架 |
| Gson | 2.10.1 | 與 production 相同的 JSON 函式庫 |
| Maven Surefire | 3.2.5 | 執行測試 |

### 兩種模式

| 模式 | 觸發方式 | 行為 |
|---|---|---|
| Regression(預設) | `mvn test` | 只重跑已儲存的種子與失敗輸入,不產生新輸入 |
| Fuzzing | 設定環境變數 `JAZZER_FUZZ=1` 再執行 | 持續產生新輸入,直到時間到或找到問題 |

PowerShell:
```
$env:JAZZER_FUZZ = "1"; mvn test "-Dtest=ServerMessageFuzzTest"
```

這個環境變數會留在同一個 PowerShell 視窗裡;之後要回到 regression 模式,先執行 `Remove-Item Env:JAZZER_FUZZ`。

執行時間用註解設定,預設 `5m`:
```java
@FuzzTest(maxDuration = "10m")
```

### 檔案位置

- 種子與失敗輸入:`test-resources/<package>/<類別名>Inputs/<方法名>/`(`pom.xml` 已把 `test-resources/` 設為 test resources 目錄),regression 模式會重跑這裡的每個檔案。Jazzer 找到失敗輸入時實際寫到哪裡,以第一次 fuzzing 模式的輸出為準
- Fuzz 過程產生的 corpus:專案根目錄的 `.cifuzz-corpus/`(不提交到 git)

### 相關的 `pom.xml` 設定

- `junit-bom`:`jazzer-junit` 會帶進 `junit-platform` 1.9.0,跟 JUnit 5.10.2 的 engine 不相容(測試探索階段會出現 `NoSuchMethodError`),用 BOM 統一成 1.10.2
- Surefire `useModulePath=false`:專案有 `module-info.java`,測試改跑在 classpath 上,避免 Jazzer agent 與反射讀取欄位遇到模組限制

### 現有 harness:`ServerMessageFuzzTest`

| 項目 | 內容 |
|---|---|
| 對象 | 真的 `TestServer.onMessage`;不呼叫 `start()`,不綁 port |
| 輸入 | `byte[]` 以 UTF-8 解碼,每一行一則訊息,最多 64 則 |
| 前綴 | 兩則選角訊息(`FAST`、`HIGH_JUMP`),並確認 server 有發出 `START` |
| 輸出觀察 | 子類別覆寫 `broadcast(String)`,收集到 list |
| Oracle | O1(由 Jazzer 偵測);O3:每則訊息處理後檢查 `choices`、`arrivedClients` 不超過 2(用反射讀取) |
| 未做 | O2;`broadcast` 收集到的內容目前只用來確認前綴,還沒有拿來檢查 |
| 雜訊抑制 | 執行時把 `System.out`/`System.err` 導向空輸出,避免 `TestServer` 每則壞訊息都印 log 拖慢速度;結束後還原 |

用 `byte[]` 而不是 `String` 當參數:Jazzer 對 `byte[]` 參數使用 libFuzzer 的 mutator,種子檔的原始 bytes 就是輸入,所以種子可以直接寫成可讀的文字檔。

第一版的 `JsonMessageFuzzTest`(測複製來的 dispatch,沒有前綴與 oracle)已移除。

## 10. 結果分析

### 輸出欄位

Jazzer(底層是 libFuzzer)執行時會印出類似:
```
#12345  NEW    cov: 85 ft: 142 corp: 23/456b exec/s: 1200 rss: 180Mb
```

| 欄位 | 意義 |
|---|---|
| `cov` | 覆蓋到的 coverage point(edge)數 |
| `ft` | features 數,比 `cov` 更細的覆蓋指標 |
| `corp` | corpus 中保留的輸入數 / 總大小;不等於不同路徑數 |
| `exec/s` | 每秒執行次數 |
| `NEW` / `REDUCE` | 找到新覆蓋 / 找到更短但覆蓋相同的輸入 |

沒有通用門檻可以判斷「多久沒增長就是飽和」或「exec/s 多少算太慢」。做法是**記錄每次執行的數字,跟自己前一次比較**。

### 每次執行要記錄的項目

| 項目 | 範例 |
|---|---|
| 日期 / commit | |
| Harness 與版本 | 例如:server 端、遊戲畫面 listener |
| 起始時間點(前綴) | 例如:選角完成後 |
| 啟用的 oracle | O1 / O2 / O3 |
| 種子 | 數量與來源 |
| 執行時間 | |
| 最終 `cov` / `ft` / `corp` / `exec/s` | |
| 發現的問題 | 對應到哪個假設 H*,或新發現 |

Harness、前綴、oracle 或種子任一項改變,數字就不能直接跟之前比較;記錄表要標註改了什麼。

### 發現問題時

1. 取得失敗輸入,手動重現
2. 判斷原因:production 程式的問題,還是 harness 本身的問題(例如 oracle 寫錯、前綴不對)
3. Production 問題:修正程式,保留失敗輸入當 regression
4. Harness 問題:修正 harness;不要直接把那類輸入排除,除非確認它不可能在真實環境出現
5. Jazzer 保存的失敗輸入不保證是最小化的,分析前可以先嘗試縮減

## 11. 執行順序

1. ~~Server 端 harness:真的 `TestServer` + 覆寫 `broadcast` + 選角前綴 + O1/O3~~(已完成,regression 模式通過;種子為手寫)
2. 用 `ServerMessageFuzzTest` 跑 fuzzing 模式,熟悉流程與輸出,並依第 10 節記錄結果
3. 實際跑一局遊戲,收集種子訊息,取代或補充手寫種子
4. 抽出 client 端遊戲畫面 listener 的解析邏輯,建立 harness + O2,驗證 H1、H2、H4
5. 納入殘留的選角畫面 listener,驗證 H3
6. 依結果決定是否擴展到其他時間點
