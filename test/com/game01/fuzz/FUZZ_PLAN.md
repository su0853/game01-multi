# Fuzz Testing 規劃

## 研究問題

> **從指定的遊戲狀態開始(主要為選角前,輔助為雙方完成選角後),對後續訊息序列進行變異,觀察接收端是否發生未處理錯誤,或違反已定義的遊戲狀態規則。**

方法上稱為:**以特定狀態為起點的訊息序列 fuzzing**。兩個起始狀態的差別與選擇理由見第 4 節。

目前進度:server 端兩個 harness 已完成,fuzzing 模式跑過三次(見第 12 節);Run 2 找到的 F1 已修正並加入 regression 種子,Run 3 確認修正後 5 分鐘內沒有再觸發。除第 12 節標明「已確認」的項目外,文中疑似問題都是待驗證的假設。

## 名詞

| 名詞 | 在本專案的意思 |
|---|---|
| Harness | 測試程式本身:建立起始狀態、把 fuzzer 產生的輸入交給被測程式、執行 oracle 檢查。本專案是 `ServerMessageFuzzTest.java` |
| 種子(seed) | 人提供的起始輸入,fuzzer 從這些輸入開始變異。放在 `test-resources/.../gameStartedMessages/` |
| Corpus | Fuzzer 執行中保留下來的輸入集合(種子 + 覆蓋到新路徑的變異結果)。產生的部分放在 `.cifuzz-corpus/` |
| Dictionary | Fuzzer 從程式碼的比較運算中學到的字串或數值,之後會插入輸入中使用 |
| Oracle | 判斷「這次執行有沒有出問題」的條件。O1、O2、O3 是三種**各自獨立**的檢查,不是依序通過的關卡 |
| 前綴 | Harness 在 fuzz 輸入之前先送出的固定訊息,用來建立起始狀態;前綴不屬於 fuzz 輸入,fuzzer 不會變異它 |

## 1. 出發點:被干擾的訊息

參考 Barton Miller 1988 年的實驗起源(https://pages.cs.wisc.edu/~bart/fuzz/Foreword1.html):雷雨夜透過撥接線路下指令,線路雜訊把輸入弄亂,導致 Unix 工具當掉。之後的實驗把隨機輸入餵給程式,**只看程式會不會 crash 或 hang**,不管功能是否正確。

這個故事提供的是思考方式:**正常輸入被破壞後,接收的程式會不會出事?**

跟一般測試的差別:

| | 一般測試 | 本規劃的 fuzz |
|---|---|---|
| 輸入 | 依規則設計的固定案例 | 正常訊息序列經變異後的結果,數量大且事先不知道內容 |
| 判斷標準 | 每個案例有精確的預期結果 | 不需要每筆輸入的精確答案,但需要清楚的判斷條件:未處理錯誤、逾時,以及明確定義的狀態/輸出規則 |

## 2. 威脅模型:應用層異常訊息

WebSocket 跑在 TCP 上,TCP 提供錯誤偵測與重傳(RFC 9293),傳輸層的位元錯誤一般不會以錯誤資料的形式交給應用程式。所以本實驗定位為**應用層異常訊息**:格式、內容、類型、數量或順序不符合預期的訊息。

可能的來源:

| 來源 | 定位 | 能影響的方向 | 條件 |
|---|---|---|---|
| 有 bug 的 client | 主要來源 | Client → Server(server 轉發後也會到另一個 client) | 無 |
| 惡意 client | 主要來源 | 同上 | 能連上 server;目前 server 沒有身分驗證 |
| 未使用 TLS 時的 MITM | 次要來源 | 雙向 | 攻擊者需具備攔截並修改通訊的能力(例如在同一網段) |

Server 會原封不動轉發座標訊息,所以 client 送出的異常內容可能抵達另一個 client。MITM 能做到哪些 client 做不到的事(例如直接修改 server 發出的訊息),要看實際網路環境與攻擊者能力,這裡不下結論。

「雜訊」是產生輸入的思考方式,不代表真實環境會發生線路雜訊。

## 3. 協定與時序

從 `TestServer.onMessage`、`GameSceneControllerMulti`、`RoleSelectController` 歸納:

```
Client A            Server            Client B
   |--- {sender,role} -->|                  |     選角
   |                     |<-- {sender,role}-|
   |<------- START ------|------ START ---->|
   |========== 起始狀態(第一個目標) =========|
   |--- {sender,x,y} --->|--- {sender,x,y}->|     遊戲中
   |--- SWAP_POS ------->|--- SWAP_POS ---->|
   |--- REACH_END ------>|                  |
   |                     |<--- REACH_END ---|
   |<-- ALL_REACHED -----|-- ALL_REACHED -->|     結束
```

| 訊息 | 方向 | Server 處理 | Client 處理 |
|---|---|---|---|
| `{sender, role}` | C→S→C | 記錄選角並轉發;人數到 `maxPlayers` 發 `START` | 選角畫面解析對方角色 |
| `START`(純字串) | S→C | — | 選角畫面完全相等比對,切到遊戲畫面 |
| `{sender, x, y}` | C→S→C | 檢查欄位存在後原封轉發 | 遊戲畫面用 Gson 解析,更新對手位置 |
| `{type:SWAP_POS}` | C→S→C | 原封轉發 | 字串 `contains` 比對,交換位置 |
| `{type:REACH_END, sender}` | C→S | 記錄到達;人數到 `maxPlayers` 發 `ALL_REACHED` 並清空 | — |
| `{type:ALL_REACHED}` | S→C | — | 字串 `contains` 比對,切到結束畫面 |

## 4. 起點:用狀態定義,而不是時間

時序圖用來**選**起點,狀態定義用來**重現**起點。決定接收端行為的是記憶體裡的資料,不是經過多久:玩家花 3 秒或 30 秒選角,只要最後的資料一樣,收到下一則訊息時的反應就一樣。Harness 不等待時間,而是送一段**正常前綴**把程式帶到指定狀態,每次執行都重建。

### Server 端的兩個起始狀態

| | 選角前(主要) | 雙方完成選角(輔助) |
|---|---|---|
| Harness 方法 | `fullSessionMessages` | `gameStartedMessages` |
| 起始狀態 | Server 剛建立:`choices`、`arrivedClients` 為空,尚未送出 `START` | `choices` 有兩筆、`arrivedClients` 為空、已送出 `START` |
| 前綴 | 無 | 兩則合法選角訊息,並確認 `START` 恰好送出一次 |
| 種子 | 正常一局的完整訊息:選角 → 遊戲中 → 到終點 | 遊戲中的訊息(座標、`SWAP_POS`、`REACH_END`) |
| 用途 | 種子只包含正常流程,讓 fuzzer 自己把訊息搬到不該出現的位置,較不受「已知漏洞」影響 | 輸入直接從遊戲中開始,把執行次數集中在遊戲中的處理路徑 |

為什麼「選角前」是主要的:F1 是先讀程式碼找到的(見第 12 節)。如果在「雙方完成選角」的種子裡另外補一則選角訊息,等於把答案放進種子,fuzzer 觸發 F1 只是重現。改用完整一局當種子時,選角訊息只出現在 `START` 之前;fuzzer 要觸發 F1,必須自己透過變異(例如 `CopyPart`)把選角訊息搬到 `START` 之後。

代價:很多變異後的輸入在選角階段就壞掉、進不了遊戲階段,花在遊戲中路徑的執行次數會變少。所以保留「雙方完成選角」當輔助。

### Client 端的起始狀態

同一個時序點,server 與 client 的狀態不一樣。以「雙方完成選角」為例:

| 接收端 | 起始狀態 | 如何建立 |
|---|---|---|
| Client | 已收到 `START`、已切換到遊戲場景、角色已建立、遊戲畫面 listener 已註冊、因場景切換排入的 FX 工作已執行完 | 尚未設計;`START` 送出不代表 client 已完成初始化,需要等待並確認上述條件 |

「雙方完成選角」狀態下在接收訊息的程式:

| 接收端 | 位置 | 備註 |
|---|---|---|
| Server | `TestServer.onMessage` | 有 catch-all |
| 遊戲畫面 listener | `GameSceneControllerMulti.setClient` 裡的 lambda | |
| 選角畫面 listener(殘留) | `RoleSelectController.onServerMessage` | 註冊後沒有移除,遊戲中仍然會收到每則訊息 |

其他起始狀態(選角中、一方已到達終點)之後再考慮。

### 狀態與訊息類型的關係

狀態與訊息類型是兩個不同的維度,可以一起使用:

- **狀態**決定起點與要觀察的接收端
- **訊息類型**用來準備種子(每種類型都有代表)、以及事後檢查 fuzz 是否探索到各類型的處理路徑

只要 harness 不強制把輸入限制成某一種類型,變異後的訊息就能跨類型(例如座標訊息被改成帶有 `type` 欄位)。

## 5. 輸入產生方式

採 **mutation-based**:提供正常的訊息序列當種子(seed corpus),由 Jazzer 變異內容、類型、數量與順序。

種子來源:

- **目前**:依 client 程式碼(`PosMsg`、`SwapMsg`、`EndMsg` 經 Gson 序列化的格式,sender 為 UUID)手寫,放在 `test-resources/com/game01/fuzz/ServerMessageFuzzTestInputs/gameStartedMessages/`。每個檔案一行一則訊息
- **之後**:實際跑一局遊戲,client 會印出「收到伺服器消息: ...」,用實際訊息取代或補充手寫種子

之後若 mutation 很難觸及某些路徑,再考慮加入結構化產生(例如用 `FuzzedDataProvider` 組欄位)。

## 6. 判斷標準(Oracle)

| 層級 | 標準 | 偵測方式 | 狀態 |
|---|---|---|---|
| O1 | 未處理錯誤:例外逃出處理流程(server 的 `catch (Exception)` 攔不到的,例如 `StackOverflowError`、`OutOfMemoryError`)、逾時 | Jazzer 回報 | server 已啟用 |
| O2 | 違反明確定義的狀態/輸出規則(見下表) | harness 檢查處理後的狀態與輸出 | R1 已確認並在 server 啟用;其餘待確認 |
| O3 | 狀態集合大小有上限(`choices`、`arrivedClients` 不超過玩家數) | harness 每則訊息處理後檢查 | server 已啟用 |

Server 的 `onMessage` 有 `catch (Exception)`,多數例外會被吃掉,所以只看 O1 很難發現問題;O2、O3 才能觀察到「沒有當掉但行為錯誤」的情況。

### O2 候選規則

O2 不能用「訊息跟種子不同」判斷錯誤,因為變異後的訊息可能仍然合法(例如格式正確的 `ALL_REACHED`)。需要先確認遊戲應有的行為,寫成規則。除 R1 外都是候選,**需要確認後才實作**:

| 編號 | 規則 | 接收端 | 狀態 |
|---|---|---|---|
| R1 | 每次執行中,server 送出 `START` 至多一次 | Server | 已確認、已實作 |
| R2 | `ALL_REACHED` 只在完成選角的兩位玩家都送過 `REACH_END` 後才送出 | Server | 候選 |
| R3 | Server 轉發的訊息,格式應符合協定表(或明確定義哪些格式可以轉發) | Server | 候選 |
| R4 | 被判定為無效並拒絕的訊息,不得改變玩家位置或勝利狀態 | Client | 候選 |
| R5 | 只有格式正確的 `ALL_REACHED` 能切換到結束畫面 | Client | 候選 |

R1 的實作:harness 收集 server 的每則 broadcast,每處理一則訊息就計算 `START` 出現的次數,超過一次即違反。用「次數」而不是「前綴之後」判斷,所以兩個起始狀態都適用。它能抓到 O3 抓不到的情況:已知玩家重送選角訊息時 `choices` 不會變大,但 server 仍會再送一次 `START`(已用暫時種子確認會觸發,確認後已刪除)。

規則違反不一定代表要修 production:記錄錯誤、忽略訊息、依規定斷線,都可能是合理反應。規則要描述「不能發生什麼」,而不是規定唯一的處理方式。

現有程式在設計上可能就違反部分候選規則(例如 R2 對應 H5)。實作時要決定:修 production、調整規則,或先記錄為已知問題。

## 7. 待驗證假設

以下都是讀程式碼得到的推測,尚未實際觸發。

| 編號 | 假設 | 位置 | 對應 | 驗證方式 |
|---|---|---|---|---|
| H1 | 用 `contains("\"type\":\"ALL_REACHED\"")` 判斷類型:任何包含這段字串的訊息(例如座標訊息的 sender 欄位)都會結束遊戲;反過來,`"type": "ALL_REACHED"`(冒號後有空格)的合法 JSON 不會被認出 | `GameSceneControllerMulti.java` 約 61、66 行 | R5 | 抽出解析邏輯即可測 |
| H2 | try/catch 只包到 `Platform.runLater` 排程為止,lambda 在 FX thread 執行時拋出的例外不在保護範圍內 | `GameSceneControllerMulti.java` 約 78–83 行;`RoleSelectController.java` 約 70 行 | O1 | 需要 JavaFX 整合測試 |
| H3 | 選角畫面 listener 沒移除,遊戲中收到內容為 `START` 的訊息會再切一次場景並重新 `setupGame()` | `RoleSelectController.java` 約 25、71–78 行 | R1 | 需要 listener 生命週期的整合測試 |
| H4 | Gson 解析時可能接受 `NaN`/`Infinity`(非標準 JSON),`setX(NaN)` 不拋例外,但對手角色可能從畫面消失 | `GameSceneControllerMulti.java` 約 76–81 行 | R4 | 解析部分可單獨測;畫面影響需整合測試 |
| H5 | `REACH_END` 不驗證 sender 是否對應實際連線;一個 client 送兩個不同 sender 就能觸發 `ALL_REACHED`。人數到 `maxPlayers` 後會清空,所以循序處理下不會無限累積 | `TestServer.java` 約 50–56 行 | R2 | Server harness 加 O2 即可測 |

H5 屬於身分驗證設計問題,fuzz 能觸發,但不一定是最適合的偵測方式;記錄下來,不作為主要目標。

## 8. Harness 設計

### Server 端(已實作)

- `new TestServer(0)` 但不呼叫 `start()`;這版 Java-WebSocket 要 `start()` 才會綁定 socket
- 子類別覆寫 `broadcast(String)`,把輸出收集起來
- `onMessage` 的 `WebSocket conn` 參數目前沒被使用,傳 `null`
- 用反射讀 `choices`(private)與 `arrivedClients`(package-private)做 O3 檢查

### Client 端:兩種測試範圍

| 範圍 | 做法 | 能回答的問題 | 注意 |
|---|---|---|---|
| 經 server 的完整路徑 | 變異 client 送出的訊息 → 真實 server → 把 server 實際廣播的內容交給 client | 在威脅模型下,異常訊息能不能抵達並影響另一個 client | 只能測到 server 會轉發的內容 |
| 直接注入 listener | 任意訊息直接交給 client listener | Client 本身的健壯性 | 發現問題後,要確認該訊息在威脅模型下是否真的能抵達 client |

### Client 端:需要的重構與整合測試

兩個 listener 是寫在 controller 裡的 lambda,依賴 JavaFX(`Platform.runLater`、`SceneManager`、`ImageView`)。

- **抽出解析邏輯**:把「解析 + 決定動作」抽成不碰 UI 的 method,例如回傳「切到結束畫面 / 更新位置 (x, y) / 交換位置 / 忽略」。可以測 H1 與 H4 的解析部分。抽出來的 method 若會修改狀態,就不是 pure function,命名與文件不要這樣稱呼
- **JavaFX/listener 整合測試**:H2 涉及 `runLater` 的非同步執行,H3 涉及 listener 的生命週期,只測抽出的解析函式無法驗證。需要另外安排在 JavaFX 環境中執行的測試,並處理第 4 節列出的 client 起始狀態條件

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
| Fuzzing | 設定環境變數 `JAZZER_FUZZ=1` 再執行 | 以種子與 `.cifuzz-corpus/` 為起點,持續產生新輸入,直到時間到或找到問題 |

PowerShell(必須在有 `pom.xml` 的專案根目錄執行):
```
$env:JAZZER_FUZZ = "1"; mvn test "-Dtest=ServerMessageFuzzTest#fullSessionMessages"
```

| 部分 | 作用 |
|---|---|
| `$env:JAZZER_FUZZ = "1"` | 設定環境變數,切換成 fuzzing 模式。沒設定就是 regression 模式 |
| `mvn test` | 用 Maven 編譯並執行測試;測試原始碼位置由 `pom.xml` 的 `testSourceDirectory`(`test/`)決定 |
| `"-Dtest=ServerMessageFuzzTest#fullSessionMessages"` | 只執行這個類別的這個方法。用類別與方法名稱指定,不是路徑;它本身不決定種子從哪裡來 |

類別裡有兩個 `@FuzzTest` 方法,fuzzing 模式建議一次只用 `#方法名` 指定一個,每次執行的紀錄才對得上是哪個 harness。Regression 模式可以只寫類別名稱,兩個方法都會跑。

種子的位置由 harness 的類別名稱與方法名稱決定(`ServerMessageFuzzTestInputs/<方法名>/`),兩種模式都會讀取。

這個環境變數會留在同一個 PowerShell 視窗裡;之後要回到 regression 模式,先執行 `Remove-Item Env:JAZZER_FUZZ`。

執行時間用註解設定,預設 `5m`:
```java
@FuzzTest(maxDuration = "10m")
```

### 檔案位置

- 種子:`test-resources/<package>/<類別名>Inputs/<方法名>/`(`pom.xml` 已把 `test-resources/` 設為 test resources 目錄),regression 模式會重跑這裡的每個檔案
- 失敗輸入:fuzzing 模式找到問題時,存在**專案根目錄**的 `crash-<hash>`(Run 2 確認)。不會自動加入 regression;要保留成 regression 時,手動搬進上面的種子目錄
- Fuzz 過程產生的 corpus:專案根目錄的 `.cifuzz-corpus/`(不提交到 git)
- `.gitattributes` 把 `test-resources/` 標成不做換行轉換,確保種子的 bytes 在各平台一致

### 相關的 `pom.xml` 設定

- `junit-bom`:`jazzer-junit` 會帶進 `junit-platform` 1.9.0,跟 JUnit 5.10.2 的 engine 不相容(測試探索階段會出現 `NoSuchMethodError`),用 BOM 統一成 1.10.2
- Surefire `useModulePath=false`:專案有 `module-info.java`,測試改跑在 classpath 上,避免 Jazzer agent 與反射讀取欄位遇到模組限制

### 現有 harness:`ServerMessageFuzzTest`

| 項目 | 內容 |
|---|---|
| 對象 | 真的 `TestServer.onMessage`;不呼叫 `start()`,不綁 port |
| 輸入 | `byte[]` 以 UTF-8 解碼,每一行一則訊息,最多 64 則 |
| 起始狀態 | 兩個方法,見第 4 節;每次執行重建新的 server |
| 輸出觀察 | 子類別覆寫 `broadcast(String)`,收集到 list |
| Oracle | O1(由 Jazzer 偵測);O3:每則訊息處理後檢查 `choices`、`arrivedClients` 不超過 2;R1:`START` 至多一次 |
| 未做 | R2–R5 |
| 雜訊抑制 | 執行時把 `System.out`/`System.err` 導向空輸出,避免 `TestServer` 每則壞訊息都印 log 拖慢速度;結束後還原 |

用 `byte[]` 而不是 `String` 當參數:Jazzer 對 `byte[]` 參數使用 libFuzzer 的 mutator,種子檔的原始 bytes 就是輸入,所以種子可以直接寫成可讀的文字檔。

## 10. 結果分析

### 輸出欄位

Jazzer(底層是 libFuzzer)執行時會印出類似下面的行(數字只是格式示意,不是實際結果;實際輸出見 [`reports/run2/console.txt`](reports/run2/console.txt)):
```
#12345  NEW    cov: 85 ft: 142 corp: 23/456b exec/s: 1200 rss: 180Mb
```

完整的主控台輸出分成幾段,每段能回答不同的問題:

| 段落 | 代表性的行 | 能回答 |
|---|---|---|
| 啟動 | `INFO: Seed: ...`、`N files found in ...`、`seed corpus: files: ...` | 讀到哪些種子與舊 corpus;這次的隨機種子 |
| 初始化 | `#N INITED cov: ... corp: ...` | 種子本身覆蓋多少 |
| 探索 | `#N NEW / REDUCE cov: ... MS: ...` | 覆蓋怎麼增長、用了哪些變異 |
| 找到問題時 | 例外訊息、`MS: ...; base unit: <sha1>`、輸入的十六進位/跳脫字串/Base64、`Test unit written to crash-...` | 失敗輸入從哪個輸入、經過哪些變異而來 |
| 結束 | `Done N runs in S second(s)`;跑滿時間時另有 recommended dictionary | 總執行次數;fuzzer 從比較運算學到的字串 |
| Maven 結尾 | `Tests run: ...`、`BUILD SUCCESS / FAILURE` | 哪個 invocation 失敗 |

`base unit` 是被變異的那個輸入的 SHA-1,可以對種子檔與 `.cifuzz-corpus/` 裡的檔案計算 SHA-1 來對照(corpus 檔名本身就是 SHA-1)。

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
| Harness 與版本 | 例如:server 端、client 經 server 路徑、client 直接注入 |
| 起始狀態 | 例如:雙方完成選角 |
| 啟用的 oracle 與規則 | O1 / O3 / O2(R1, R2) |
| 種子 | 數量與來源 |
| 執行時間 | |
| 最終 `cov` / `ft` / `corp` / `exec/s` | |
| 發現的問題 | 對應到哪個假設 H* 或規則 R*,或新發現 |

Harness、起始狀態、oracle/規則或種子任一項改變,數字就不能直接跟之前比較;記錄表要標註改了什麼。

原始輸出要存檔,放在 `reports/runN/`。libFuzzer 的統計行(`#N NEW cov: ...`)只寫到主控台、不進 surefire 報告,所以執行時就要保存整段輸出。在專案根目錄執行,例如:

```powershell
New-Item -ItemType Directory -Force test\com\game01\fuzz\reports\run3
```

```powershell
$env:JAZZER_FUZZ = "1"; cmd /c "mvn test -Dtest=ServerMessageFuzzTest#fullSessionMessages > test\com\game01\fuzz\reports\run3\console.txt 2>&1"
```

透過 `cmd /c` 轉向,是因為 libFuzzer 的統計寫在 stderr;Windows PowerShell 5.1 對 native 程式的 `2>&1` 會把每行包成錯誤物件,`Tee-Object` 也會存成 UTF-16。輸出不會顯示在畫面上,跑完再打開檔案看。

執行後再複製 `target/surefire-reports/com.game01.fuzz.ServerMessageFuzzTest.txt` 與 crash 檔(若有)。Run 2 的紀錄順序(報告 → 解讀 → 決策 → 修正後驗證)可作為範本。

### 發現問題時

1. 取得失敗輸入,手動重現
2. 判斷原因:production 程式的問題,還是 harness 本身的問題(例如規則寫錯、起始狀態沒建立好)
3. 確認這個輸入在威脅模型下能否抵達該接收端(尤其是直接注入 client listener 的測試)
4. Production 問題:修正程式,保留失敗輸入當 regression
5. Harness 問題:修正 harness;不要直接把那類輸入排除,除非確認它不可能在真實環境出現
6. Jazzer 保存的失敗輸入不保證是最小化的,分析前可以先嘗試縮減

## 11. 執行順序

1. ~~Server 端 harness:真的 `TestServer` + 覆寫 `broadcast` + 起始狀態 + O1/O3~~(已完成,regression 模式通過;種子為手寫)
2. ~~用 `ServerMessageFuzzTest` 跑 fuzzing 模式,熟悉流程與輸出,並依第 10 節記錄結果~~(Run 1,見第 12 節)
3. ~~加入「選角前」起始狀態(`fullSessionMessages`)與 R1~~(已完成,regression 模式通過)
4. ~~用 `fullSessionMessages` 跑 fuzzing 模式(Run 2),看 fuzzer 能否在種子不含答案的情況下觸發 F1~~(約 2 秒觸發,見第 12 節)
5. ~~依 Run 2 結果處理 F1:修 server,或先記錄為已知問題~~(先記錄為已知問題以理解問題,之後修正;見第 12 節 Run 2 的決策)
6. ~~用 fuzzing 模式重跑 `fullSessionMessages`(Run 3),確認 F1 不再觸發,並觀察修正後能探索多深~~(5 分鐘無失敗,`cov` 停在 69;見第 12 節)
7. 實際跑一局遊戲,收集種子訊息,取代或補充手寫種子
8. 確認其餘 O2 候選規則,在 server 端實作 R2、R3
9. 抽出 client 遊戲畫面 listener 的解析邏輯,以「直接注入」範圍測 H1、H4,並確認發現的問題在威脅模型下能否抵達
10. 設計 client 起始狀態的建立方式,安排 JavaFX/listener 整合測試驗證 H2、H3
11. 建立「經 server 的完整路徑」測試
12. 依結果決定是否擴展到其他起始狀態(例如一方已到達終點)

## 12. 執行紀錄

### Run 1(2026-12-19)

| 項目 | 值 |
|---|---|
| Commit | `4dc8a60` |
| Harness | Server 端 `ServerMessageFuzzTest` |
| 起始狀態 | 雙方完成選角 |
| 啟用的 oracle | O1、O3 |
| 種子 | 4 個,依 client 程式碼手寫,全部是遊戲中的訊息(座標、`SWAP_POS`、`REACH_END`) |
| 執行時間 | 301 秒(預設 `5m`) |
| 執行次數 | 564,819 次,約 1,960 exec/s |
| 結束時 | `cov: 60  ft: 259  corp: 74/23Kb  rss: 1918Mb` |
| Fuzzer 回報的問題 | 無 |
| 事後人工確認的問題 | F1(見下) |

#### 觀察 1:覆蓋率提早停止增長

輸出後段 `cov` 一直是 60,大多是 `REDUCE`(找到更短但覆蓋相同的輸入)。表示後段幾乎沒有探索到新的程式路徑。

#### 觀察 2:corpus 與 dictionary 裡沒有選角訊息

執行結束後檢查 `.cifuzz-corpus/` 的 132 個輸入:

| 內容 | 檔案數 |
|---|---|
| 含 `REACH_END` | 40 |
| 含 `SWAP_POS` | 27 |
| 含 `"role"` | 0 |

Jazzer 結束時印出的 recommended dictionary 中:

- 有 `SWAP_POS`、`REACH_END`,以及大量變形片段(`REACS`、`RUAC7_END`、`SWOS`、`WAP_POS`…)。這些字串出現在 `TestServer` 的 `"SWAP_POS".equals(...)`、`"REACH_END".equals(...)` 比較中,Jazzer 透過攔截字串比較學到它們
- `\000\000`、`\377\377\377\377` 這類項目來自數值比較(例如長度或常數),跟訊息語意無關
- **沒有 `role`、`sender`、`x`、`y`**。這些是 `obj.has("...")` 的欄位名稱

推測原因(未驗證):`has()` 是 Gson 內部的 map 查詢,可能先比對 hash,不一定會進入 Jazzer 能攔截的字串比較,所以 fuzzer 沒有得到「`role` 這個字很重要」的提示。種子裡也沒有 `role`;前綴中的選角訊息不屬於 fuzz 輸入,fuzzer 看不到。

#### F1(已確認):遊戲開始後,server 仍接受新 sender 的選角訊息

**觸發方式**:把下面這一行暫時放成種子,用 regression 模式執行(確認後已刪除):

```
{"sender":"33333333-3333-3333-3333-333333333333","role":"FAST"}
```

結果:

```
O3 違反：choices=3, arrivedClients=0（上限 2），第 0 則訊息：{"sender":"3333...","role":"FAST"}
```

**程式路徑**(`TestServer.java` 約 35–43 行):

```java
if (obj.has("role")) {                       // 只要有 role 欄位就當作選角訊息
    String sender = obj.get("sender").getAsString();
    String role = obj.get("role").getAsString();
    choices.put(sender, role);               // 沒有檢查遊戲是否已開始、sender 是否是已知玩家
    broadcast(message);
    if (choices.size() >= maxPlayers) {      // 前綴之後已經是 2,永遠成立
        broadcast("START");
    }
}
```

Server 沒有「遊戲已開始」的狀態,也不檢查 sender 是否為前綴中的兩位玩家。所以起始狀態之後收到選角訊息時:

1. 新的 sender 會加入 `choices`,map 變大 → **違反 O3**。惡意 client 換 sender 持續送,map 會持續增長
2. `choices.size() >= 2` 已成立,每則選角訊息都會讓 server **再廣播一次 `START`** → 違反候選規則 R1(尚未實作成檢查,是讀程式碼推得)
3. 同一個已知 sender 重送選角訊息,不會讓 map 變大(O3 不會觸發),但仍然會再廣播 `START`,並覆蓋該玩家的角色

第 2 點接上 H3:client 殘留的選角畫面 listener 收到 `START` 後,可能再切一次場景。H3 仍需 client 端整合測試才能確認。

**F1 的發現來源**:F1 是讀程式碼推測、再用手寫輸入確認的,**不是 fuzzer 找到的**。之後 fuzzer 若觸發 F1,要依種子是否已包含答案來判斷那是「重現」還是「自行發現」。

#### 學到的事

- **「fuzzer 沒找到問題」不代表沒有問題**。這次是因為輸入空間裡缺少選角訊息,fuzzer 沒有探索到那條路徑
- **其他階段的訊息,在後面的狀態下仍然是有意義的輸入**。選角訊息在時序圖上屬於起始狀態之前,但 server 在遊戲中仍然會處理它
- **補種子的方式會影響結果的意義**。在知道 F1 之後才往「雙方完成選角」的種子補選角訊息,等於把答案放進種子。所以改為新增「選角前」起始狀態,種子只放正常一局的流程(見第 4 節)
- 檢查 corpus 與 dictionary 可以看出 fuzzer 實際探索了什麼,是判斷結果可信度的重要步驟

#### 其他

- `rss: 1918Mb` 接近 libFuzzer 預設記憶體上限 2048MB。JVM 本身佔用較多記憶體,目前不視為問題;之後跑更久若出現 `rss limit exhausted`,先懷疑這個上限,不一定是程式 bug
- 輸出欄位補充:`L:` 是這筆輸入的長度;`MS:` 是使用的變異方式(例如 `EraseBytes` 刪除、`CopyPart` 複製片段、`CMP` 依比較結果替換);`DE:` 是使用的 dictionary 項目

#### Run 1 之後的調整

- 新增 `fullSessionMessages`(選角前起始狀態,種子為完整一局,選角訊息只在 `START` 之前)
- 實作 R1(`START` 至多一次),兩個方法都啟用
- `gameStartedMessages` 的種子維持原樣,不補選角訊息
- 因為 harness、起始狀態、oracle 都改了,Run 2 的數字不能直接跟 Run 1 比較

### Run 2(2026-12-19)

| 項目 | 值 |
|---|---|
| Commit | `910bd50` |
| Harness | Server 端 `ServerMessageFuzzTest#fullSessionMessages` |
| 起始狀態 | 選角前(server 剛建立,無前綴) |
| 啟用的 oracle | O1、O3、R1 |
| 種子 | 3 個,依 client 程式碼手寫的正常一局流程;選角訊息只出現在 `START` 之前 |
| 執行時間 | 測試約 2.6 秒(Maven 總計約 4.5 秒),但 fuzzing 本身不到 1 秒(`Done 9 runs in 0 second(s)`);其餘是 JVM 啟動與插樁 |
| 執行次數 | 共 9 次:初始化跑種子 7 次(`#7 INITED`),之後第 2 次變異(`#9`)就失敗 |
| 初始化時 | `cov: 60  ft: 102  corp: 3/977b  rss: 1357Mb` |
| 失敗前 | `#8 NEW cov: 60 ft: 106 corp: 4/1422b`(只多了 1 個輸入) |
| Fuzzer 回報的問題 | O3 違反:`choices=3`,發生在第 2 則訊息 |

`Tests run: 5` 的組成:3 個種子 + 1 個空輸入 + 1 次 fuzzing 執行;失敗的是第 5 次(fuzzing 執行)。

Run 2 紀錄的順序:**報告 → 解讀 → 決策 → 修正後驗證**。

#### 報告

原始輸出放在 [`reports/run2/`](reports/run2/):

| 檔案 | 內容 | 來源 |
|---|---|---|
| [`console.txt`](reports/run2/console.txt) | 主控台輸出,從 libFuzzer 啟動到 Maven 結束 | 從 VSCode 終端機複製。最初只複製了後段(從 `[ERROR] Tests run` 開始),之後往上捲動補回 libFuzzer 啟動之後的內容。更前面的啟動訊息已被終端機的捲動上限移除,Run 2 的 surefire XML 也已被之後的 regression 執行覆蓋;啟動訊息內容見下方「啟動時的插樁警告」 |
| [`surefire-summary.txt`](reports/run2/surefire-summary.txt) | 測試結果摘要與失敗的 stack trace | `target/surefire-reports/com.game01.fuzz.ServerMessageFuzzTest.txt` |
| [`crash-input.txt`](reports/run2/crash-input.txt) | 觸發失敗的完整輸入 | Jazzer 寫出的 `crash-82e23cdba1ff09531da9e57f0cfa8df750e10b91` |

報告中最關鍵的一行:

```
java.lang.AssertionError: O3 違反：choices=3, arrivedClients=0（上限 2），第 2 則訊息：{"sender":"22222222-...-222222222222","role":"HIGH_22222","role":"HIGH_JUMP"}
    at ...ServerMessageFuzzTest.checkStateBounds(ServerMessageFuzzTest.java:78)
```

從這行能讀出:哪個 oracle(O3)、違反時的狀態(`choices=3`)、第幾則訊息(第 2 則,從 0 起算)、harness 的哪個檢查(`checkStateBounds`)。

注意:libFuzzer 的統計行直接寫到主控台,不會進 surefire 報告。這次差點遺失,之後的 run 要在執行時把整段主控台輸出存檔(見第 10 節)。

##### 啟動時的插樁警告

libFuzzer 啟動前,主控台會先印出約 2,000 行,大多是 stack trace(`at org.junit.platform...`)。終端機的捲動上限因此把更早的內容移除。以修正後同樣設定的 regression 執行對照,這段內容是:

- Jazzer 載入 hook 與 sanitizer 的 `INFO: Loaded N hooks from ...`,以及 `INFO: Instrumented com.game01.network.TestServer` 等專案類別的插樁訊息(**專案類別插樁成功**)
- 21 則 `WARN: Failed to instrument java/util/regex/Pattern...`(另有 `Matcher`、`ProcessBuilder` 各 1 則),原因是 `Unsupported class file major version 67`,每則後面接一長串 stack trace

Major version 67 是 Java 23(本機為 23.0.2)。Jazzer 0.22.1 內建的 ASM 讀不了 Java 23 的 JDK 類別,所以無法在正規表示式與 `ProcessBuilder` 上掛 hook,相關的 sanitizer(regex 注入、命令注入等)不會生效。本專案沒有使用這些 API,**不影響這次的結果**;但若之後的 harness 涉及正規表示式,要記得這個限制,或改用 Jazzer 支援的 JDK 版本執行。

#### 解讀

##### 主控台輸出逐段解讀

**啟動與種子載入**

```
INFO: Seed: 234487147
INFO:        0 files found in ...\.cifuzz-corpus\...\fullSessionMessages
INFO:        3 files found in ...\target\test-classes\...\fullSessionMessages
INFO:        3 files found in ...\Temp\jazzer-java-seeds7247916210477416480
INFO: seed corpus: files: 6 min: 133b max: 503b total: 1954b rss: 1357Mb
```

- `Seed: 234487147`:這次變異所用的隨機種子(跟「種子輸入」不同)。libFuzzer 可以用同一個值讓變異順序重現;Jazzer JUnit 模式要怎麼指定還沒確認
- `.cifuzz-corpus` 是 0 個:這是 `fullSessionMessages` 第一次 fuzzing,沒有之前留下的 corpus
- 種子讀到 6 個,但 Temp 目錄那 3 個是 Jazzer 複製出來的同一批種子。`min: 133b` 是 `roles_only`、`max: 503b` 是 `full_game`

**初始化**

```
#7      INITED cov: 60 ft: 102 corp: 3/977b exec/s: 0 rss: 1357Mb
```

- `corp: 3/977b`:去掉重複後剩 3 個種子,133 + 503 + 341 = 977 bytes,剛好是 3 個種子檔的大小
- `cov: 60`:光是正常一局的種子就覆蓋了 60 個 edge。Run 1 跑了 5 分鐘,最後也是 `cov: 60`(harness 不同,只能粗略比較)

**變異**

```
#8      NEW    cov: 60 ft: 106 corp: 4/1422b lim: 503 exec/s: 0 rss: 1357Mb L: 445/503 MS: 2 EraseBytes-Custom-
```

第 1 次變異:刪掉一段(`EraseBytes`),`cov` 沒變、`ft` 多了 4,所以被收進 corpus。這個輸入就是 `.cifuzz-corpus/.../fullSessionMessages/` 裡唯一的檔案(445 bytes)。

**失敗**

```
MS: 2 CopyPart-Custom-; base unit: fe21367953e3eaedc6253b58c5c02f4c1611c21e
```

- `base unit` 是被拿來變異的那個輸入的 SHA-1。對種子檔計算 SHA-1 後,`fe21367...` 是 **`roles_only`**(只有 A、B 兩則正常選角訊息)
- `MS: 2 CopyPart`:做了 2 次「把輸入的一段複製到另一個位置」。把 `roles_only` 和失敗輸入做 diff,正好是兩段插入:

| 次序 | 插入位置 | 插入內容 | 效果 |
|---|---|---|---|
| 1 | 第 1 行 sender 中間 | `1-1111-...-111111111111","role":"FAST"}⏎{"sender":"22222222-2222-2222-2222-2222222` | 原本的兩行變成三行:多出一則 sender 為「B 的前段 + A 的後段」的選角訊息 |
| 2 | B 那行的 `role` 值中間 | `22222","role":"HIGH_` | B 那行多了一個重複的 `"role"` 欄位(跟失敗無關) |

- 接著的十六進位、跳脫字串、`Base64:` 三行是同一個失敗輸入的三種寫法
- `Test unit written to ...crash-82e23...`:失敗輸入的存檔位置
- `Done 9 runs in 0 second(s)`:總共只執行了 9 次

**覆蓋率沒有引導到這個 bug**

失敗輸入走的程式路徑跟正常選角一樣(都是 `if (obj.has("role"))` 分支),沒有新的 edge,只是**狀態不同**(第三次進入這個分支時 `choices` 已經有 2 人)。所以 coverage 回饋沒有「帶」fuzzer 找到它;是種子裡已經有兩則選角訊息,`CopyPart` 很容易複製出第三則。這也說明為什麼 oracle(O3)在這個專案很重要:**coverage 看的是程式碼路徑,F1 是狀態錯誤**,只有 oracle 檢查得到(見第 14 節)。

##### 失敗輸入

`crash-input.txt` 共 3 行:

```
{"sender":"11111111-1111-1111-1111-111111111111","role":"FAST"}
{"sender":"22222222-2222-2222-2222-22222221-1111-1111-1111-111111111111","role":"FAST"}
{"sender":"22222222-2222-2222-2222-222222222222","role":"HIGH_22222","role":"HIGH_JUMP"}
```

##### Server 處理過程

| 行 | 發生什麼 | `choices` | `START` 累計 |
|---|---|---|---|
| 0 | 玩家 A 正常選角 | 1 | 0 |
| 1 | **`CopyPart` 複製出來的一則**:sender 是 B 的前段 + A 的後段,成為不存在的玩家;server 照樣接受 | 2 | 1 |
| 2 | 真正的 B(`2222...2222`)送來選角,兩個位置已被占用,B 成為第三個玩家 | **3 → O3 違反** | 2 |

第 2 行同時違反 R1(`START` 送出第 2 次);harness 先檢查 O3,所以只回報 O3。

##### 判斷:F1 由 fuzzer 自行觸發

- **種子不含答案**:3 個種子的選角訊息都在 `START` 之前,沒有任何種子在 `START` 之後放選角訊息
- **有直接證據**:`base unit` 指向 `roles_only`,diff 結果與 `MS: 2 CopyPart` 吻合,失敗輸入確實是 fuzzer 從正常種子變異出來的,不是推測
- **Oracle 早於發現**:O3 在 Run 1 之前就已定義,不是知道 F1 之後才加的
- **觸發路徑不是預先設想的**:原本設想的 F1 是「遊戲開始後,新的 sender 送選角訊息」。Fuzzer 找到的是「一則 sender 損壞的選角訊息先占走玩家位置並觸發 `START`,真正的玩家之後被當成第三人」

限制:F1 是已知問題,這次是驗證 harness 能否在不給答案的情況下觸發它,而不是發現未知問題。

##### 這次多看到的問題

- **損壞的 sender 能占走玩家位置**:server 不檢查 sender 是否對應實際連線(H5 的身分驗證問題),所以一則 sender 損壞的訊息就能讓遊戲以不存在的玩家開局。這不需要惡意 client,一則異常訊息就足夠,最接近第 1 節「訊息被干擾」的情境
- **重複欄位不被拒絕**:第 2 行有兩個 `"role"` 欄位,Gson 沒有拋例外,server 照常處理。跟這次的失敗無關,但表示 server 不會拒絕格式異常的 JSON

##### 學到的事

- **很快找到代表這個 bug 很淺**:第 2 次變異就觸發。Run 1 沒找到,原因是輸入空間裡完全沒有選角訊息,而不是這個 bug 難以觸發。這說明種子涵蓋哪些訊息類型,影響比執行時間大
- **完整的主控台輸出才能證明變異來源**:最初只保存了結尾,只能從輸入內容推測;補回 `MS:` 與 `base unit` 後才能確認是哪個種子、經過哪些變異
- **Fuzzer 找到的路徑可能比人預想的更貼近真實情況**。人預想的是刻意攻擊(新的 sender),fuzzer 找到的是資料損壞(sender 被改壞)
- **同一則輸入可能違反多個 oracle**,harness 只會回報第一個被檢查到的。分析時要手動確認其他 oracle 是否也被違反

#### 決策

##### D1:先記錄為已知問題,不修 server

- **理由**:先弄清楚問題本身(觸發路徑、違反哪些 oracle、與 client 端的關係),再決定修法。直接修會跳過理解的步驟
- **代價**:`fullSessionMessages` 在 F1 存在時約 2 秒就停,無法繼續探索(見第 13 節)
- 對應 commit:`337374c`

##### D2:修 server 端的 F1,client 的 listener 先不動

理解問題後,先釐清 F1 與「選角畫面 listener 沒有移除」是兩個不同的問題:

| | F1 | 選角 listener 沒移除(H3) |
|---|---|---|
| 位置 | Server:`TestServer` 的選角分支 | Client:`RoleSelectController` 第 25 行註冊後沒移除;`TestClient` 也沒有移除 listener 的方法 |
| 問題 | 開始後仍接受選角訊息,`choices` 變大並再廣播 `START` | Client 收到第二個 `START` 時,**可能**再切一次場景 |
| 證據 | Fuzzer 觸發,已確認 | 讀程式碼推測,未驗證 |

兩者的關係:server 多送 `START`(F1),client 殘留的 listener 才有機會收到(H3)。**只修 listener 不會讓 server 停止違反 O3/R1**,而且目前沒有測試能證明 listener 的修改有效(H3 需要 JavaFX 整合測試,第 11 節第 10 步)。所以這次只修 server,H3 維持為假設。

##### D3:修法是加入「已開始」狀態,不是把 `>=` 改成 `==`

先試了最小的修改:只把 `if (choices.size() >= maxPlayers)` 改成 `==`。用 regression 模式跑兩個案例(輸出見 [`reports/f1-fix/attempt-equals.txt`](reports/f1-fix/attempt-equals.txt)):

| 案例 | 改成 `==` 的結果 | 原因 |
|---|---|---|
| Run 2 的失敗輸入(真的 B 成為第三人) | **仍失敗**:O3 違反 `choices=3` | `choices.put` 在判斷之前,資料照樣寫入;只是不再送 `START` |
| 已知 sender 在 `START` 後重送選角 | **仍失敗**:R1 違反,`START` 送出 2 次 | `put` 只覆蓋,大小仍是 2,`== 2` 成立 |

結論:問題不在條件寫法,而在「開始之後根本不該處理選角訊息」。改為新增 `started` 狀態,在寫入之前就擋掉:

```java
if (obj.has("role")) {
    if (started) {
        // 遊戲已開始:選角已鎖定,忽略後續選角訊息(F1)
    } else {
        choices.put(sender, role);
        broadcast(message);
        if (choices.size() >= maxPlayers) {
            started = true;     // START 只會送出一次
            broadcast("START");
        }
    }
}
```

`started` 不需要重設:目前沒有回到選角畫面的流程,`arrivedClients.clear()` 只是讓同樣兩名玩家進下一關。

##### D4:修正範圍不包含的部分

| 不修的部分 | 理由 | 去向 |
|---|---|---|
| `START` 之前,sender 損壞的訊息仍能占走玩家位置 | Server 無法分辨「sender 損壞」與「真的新玩家」;根本解法是把 sender 綁定到 WebSocket 連線(`conn`),屬於較大的設計變更,harness 也要改(目前傳入 `null`) | 已知限制,見第 13 節 F2 |
| `REACH_END` 同樣不檢查 sender | 未知 sender 加一名真玩家就能湊滿 2 人,提早觸發 `ALL_REACHED`。O3 抓不到(集合大小沒超過 2),需要新規則 | 讀程式碼推測,未驗證;第 11 節第 8 步(R2/R3) |
| Client 選角 listener 沒移除 | 見 D2 | H3 |

##### D5:把失敗輸入加入 regression 種子

`fullSessionMessages` 的種子目錄新增兩個檔案,之後每次 `mvn test` 都會檢查 F1 沒有復發:

| 種子 | 內容 | 對應 |
|---|---|---|
| `regression_f1_run2` | Run 2 的失敗輸入,原樣複製 | O3 |
| `regression_f1_resend` | 正常選角後,已知 sender 再送一次選角 | R1(D3 中 `==` 擋不住的案例) |

影響:種子裡從此有 `START` 之後的選角訊息。之後的 fuzzing 結果不能再用「種子不含答案」來論證「fuzzer 自行發現」,Run 3 的數字也不能直接跟 Run 2 比較。

#### 修正後驗證

Regression 模式(`mvn test -Dtest=ServerMessageFuzzTest`)全部通過,輸出見 [`reports/f1-fix/after-fix.txt`](reports/f1-fix/after-fix.txt):

```
Tests run: 11, Failures: 0, Errors: 0, Skipped: 0
```

11 = `fullSessionMessages` 5 個種子 + 空輸入,加上 `gameStartedMessages` 4 個種子 + 空輸入。

之後以 fuzzing 模式重跑,見 Run 3。

### Run 3(2026-12-20)

| 項目 | 值 |
|---|---|
| Commit | `af9b72b`(F1 修正後) |
| Harness | Server 端 `ServerMessageFuzzTest#fullSessionMessages` |
| 起始狀態 | 選角前 |
| 啟用的 oracle | O1、O3、R1 |
| 種子 | 5 個:原本 3 個正常流程 + 2 個 F1 regression 種子(D5);另有 Run 2 留下的 corpus 1 個 |
| 執行時間 | 301 秒(預設 `5m`),Maven 總計 5 分 5 秒 |
| 執行次數 | 621,320 次,約 2,064 exec/s |
| 初始化時 | `#12 INITED cov: 61  ft: 110  corp: 5/1619b` |
| 結束時 | `#621320 DONE cov: 69  ft: 355  corp: 86/35Kb  rss: 1919Mb` |
| Fuzzer 回報的問題 | 無(`Tests run: 7, Failures: 0`) |

`Tests run: 7` 的組成:5 個種子 + 1 個空輸入 + 1 次 fuzzing 執行。

跟 Run 2 不能直接比較:程式(F1 修正)與種子(D5)都改了。

#### 報告

原始輸出放在 [`reports/run3/`](reports/run3/):

| 檔案 | 內容 | 來源 |
|---|---|---|
| [`console.txt`](reports/run3/console.txt) | 完整主控台輸出(3,511 行),包含啟動時的插樁警告 | 依第 10 節的 `cmd /c "... > console.txt 2>&1"` 直接寫入,第一次完整保存 |
| [`surefire-summary.txt`](reports/run3/surefire-summary.txt) | 測試結果摘要 | `target/surefire-reports/com.game01.fuzz.ServerMessageFuzzTest.txt` |

沒有失敗,所以沒有 crash 檔。

#### 解讀

##### 啟動與初始化

```
INFO: Seed: 1967429011
INFO:        1 files found in ...\.cifuzz-corpus\...\fullSessionMessages
INFO:        5 files found in ...\target\test-classes\...\fullSessionMessages
INFO: seed corpus: files: 11 min: 133b max: 503b total: 3275b rss: 1388Mb
#12     INITED cov: 61 ft: 110 corp: 5/1619b exec/s: 0 rss: 1389Mb
```

- `.cifuzz-corpus` 的 1 個檔案是 Run 2 第 1 次變異收進來的輸入(445 bytes)。Fuzzer 會沿用之前的 corpus
- 讀到 11 個輸入,初始化後只保留 5 個:沒有帶來新覆蓋的輸入不會留在 corpus
- `cov: 61`,比 Run 2 初始化時多 1:regression 種子會走到新加的「遊戲已開始,忽略選角訊息」分支
- 啟動時的插樁警告同樣是 21 則(見 Run 2「啟動時的插樁警告」)

##### 覆蓋率增長

| `cov` | 第一次達到 | 說明 |
|---|---|---|
| 61 | `#12`(初始化) | 種子本身 |
| 64 | `#13` | 第 1 次變異 |
| 66 | `#25` | |
| 68 | `#33` | |
| 69 | `#484` | 之後約 62 萬次都沒有再增加 |

- **覆蓋率在前 500 次就到頂**,剩下約 99.9% 的執行時間 `cov` 都是 69。後段大多是 `REDUCE`(找到更短、覆蓋相同的輸入)
- `ft` 從 110 增加到 355,表示同一批程式碼被以更多不同的方式(例如不同的執行次數組合)走過,但沒有新的程式路徑
- 跟 Run 1 一樣,`TestServer` 本身很小,分支數有限,很快就被走完。要再往下找問題,靠的是 oracle,不是更長的執行時間

##### F1 修正在 fuzzing 下的表現

執行後檢查 `.cifuzz-corpus/` 的 145 個檔案:

| 內容 | 檔案數 |
|---|---|
| 含 `"role"` | 86 |
| 含 3 行以上的選角訊息 | **28** |
| 含 `REACH_END` | 40 |
| 含座標(`"x"` 與 `"y"`) | 44 |
| 含 `SWAP_POS` | 32 |
| 含非 JSON 的行 | 46 |

- **有 28 個輸入含 3 行以上的選角訊息**,也就是 Run 2 那類會觸發 F1 的輸入。Fuzzer 仍然持續產生它們,但修正後 O3、R1 都沒有被違反。這比 regression 種子更有說服力:不只那兩個寫死的案例,fuzzer 變異出的各種變形也都通過
- 跟 Run 1(`gameStartedMessages`,corpus 中 0 個含 `"role"`)相比,這次各類訊息都有出現,探索的範圍較完整

##### Recommended dictionary

- 新出現 `"START"`、`{"type":"ALL_REACHED"}`、`{"type":"SWAP_POS"}`。來源是 harness 計算 `START` 次數的 `"START".equals(b)`(`ServerMessageFuzzTest.java` 第 113 行):`b` 是 server 廣播的每則訊息,Jazzer 會記下比較的兩邊,所以 `START` 和被拿來比較的廣播內容(`ALL_REACHED`、`SWAP_POS`)都進了 dictionary。Harness 的類別也被插樁,fuzzer 因此也會從 harness 學字串。`START`、`ALL_REACHED` 是 server 送出的訊息,不是 client 送給 server 的,對探索 server 幫助有限
- 仍然**沒有 `role`、`sender`、`x`、`y`**,跟 Run 1 的觀察一致(`obj.has()` 的欄位名稱沒被學到;原因仍是推測)
- 有一筆是被變異過的座標訊息片段(`{"\000\000nder":"2222222222-222222","x":399.0,...}`),表示 fuzzer 會把整段訊息當作 dictionary 項目重複使用

##### 判斷

- **F1 已修正,在 fuzzing 下也成立**:5 分鐘、62 萬次執行,含 28 個 F1 類型的 corpus 輸入,沒有任何 oracle 違反
- **沒有發現新問題,不代表沒有問題**:現有 oracle 只有 O1、O3、R1。第 13 節的 F2(`START` 前損壞 sender 占位)與 D4 的 `REACH_END` 問題都不會違反這三個,所以即使 fuzzer 產生了相關輸入,也不會被回報
- `rss: 1919Mb`,跟 Run 1 一樣接近 2048MB 上限,沒有出現 `rss limit exhausted`

#### 決策

- 不需要修改程式或 harness
- **下一步優先補 oracle,而不是延長執行時間**:覆蓋率在前 500 次就到頂,多跑幾小時預期只會增加 `REDUCE`。依第 11 節第 8 步,先把 `REACH_END` 的 sender 檢查等規則定義成 R2/R3,讓 fuzzer 能回報目前看不到的問題

## 13. 已知問題

| 編號 | 內容 | 發現方式 | 狀態 | 對應 |
|---|---|---|---|---|
| F1 | `START` 之後的選角訊息仍被處理:`choices` 超過 `maxPlayers`,並再次廣播 `START` | Run 1 前人工推測並以手寫輸入確認;Run 2 由 fuzzer 自行觸發 | **已修正**(新增 `started` 狀態,見第 12 節 Run 2 的 D3);有 regression 種子 | O3、R1 |
| F2 | `START` 之前,sender 損壞或未知的選角訊息能占走玩家位置並觸發 `START`;真正的玩家之後被忽略 | Run 2 解讀時發現(F1 修正前,同一輸入會讓真玩家成為第三人) | 已知限制,**不修正**:需把 sender 綁定到連線,屬設計變更(見 D4) | H5 |

README 的 Known issues 也有列出。

### F1 修正前,不修正對 fuzz 的影響(D1 期間,已結束)

- 失敗輸入不加入 regression,否則 `mvn test` 會一直失敗
- `fullSessionMessages` 約 2 秒就再次觸發 F1,幾乎沒有時間探索其他路徑
- 要繼續探索,只能讓 harness 略過 F1,等於在輸入或 oracle 上加限制

修正後這些限制都解除:失敗輸入已加入 regression 種子(D5),harness 不需要略過任何行為。

### F2 對 fuzz 的影響

F2 不會觸發現有 oracle:修正後,損壞的 sender 占位時,真正的玩家被忽略,`choices` 維持 2、`START` 只有一次。所以 F2 不會擋住 fuzzing,但也不會被回報。要偵測它需要新的規則,例如「`choices` 中的 sender 必須對應實際連線」,這得先做 D4 的設計變更。

## 14. 這個 fuzz 的定位

### 範圍:unit 層級的 coverage-guided fuzzing

Harness 直接呼叫 `TestServer.onMessage()`,不開 socket、不經過網路,測的是單一類別的邏輯(in-process fuzzing)。測試範圍跟 unit test 相同,差別在輸入與判斷方式:

| | Unit test | 本專案的 fuzz | Miller 1988 |
|---|---|---|---|
| 範圍 | 單一類別/函式 | 單一類別(`TestServer`) | 整個程式 |
| 輸入 | 人寫的固定案例 | Fuzzer 依 coverage 回饋變異產生 | 純隨機 |
| 回饋 | 無 | 有(coverage-guided,灰箱) | 無(黑箱) |
| 判斷標準 | 每個案例各自的預期輸出 | 對所有輸入都成立的通用規則(O1/O2/O3) | 只看 crash / hang |

與 property-based testing 相近;差別是 fuzzer 會依 coverage 回饋,往沒走過的路徑產生輸入。

### Bug 類型:偏向「設計之外的行為」

- C/C++ 的 fuzz 有大量 bug 是記憶體錯誤(越界、use-after-free),由 sanitizer 自動偵測,不需要人定義什麼是錯
- Java 由 JVM 管理記憶體,這類錯誤幾乎不存在。能自動偵測的只剩未捕捉例外、`StackOverflowError` / `OutOfMemoryError`、逾時(O1)
- `TestServer` 以 `catch (Exception)` 吞掉例外,所以 O1 也很難觸發

因此在這個專案,**什麼算 bug 是由 oracle 定義的**。F1 能被找到,是因為 O3 寫下了設計假設「玩家最多 `maxPlayers` 人」;若沒有 O3 與 R1,Run 2 的輸入會安靜地跑完,不會被視為問題。

結論:**fuzzer 負責找輸入,oracle 負責定義錯誤。** 在 memory-safe 的語言中,oracle 的設計幾乎決定了能找到什麼,所以補齊 R2–R5(第 6 節)比延長執行時間更重要。

### 往外擴大的方向

- **擴大範圍**:經過真實 WebSocket 連線,或測 client 端的 JavaFX 部分(第 11 節第 10、11 步)。較接近 system 層級,但執行速度會慢很多
- **其他 oracle 類型**:Jazzer 內建反序列化、注入類的 sanitizer,但本專案沒有使用相關 API,用處有限
