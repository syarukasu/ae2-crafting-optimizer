# AE2 Crafting Optimizer (ACO)

[English](README.md) · [リリース一覧](https://github.com/syarukasu/ae2-crafting-optimizer/releases)

ACOは、Minecraft 1.20.1 Forge版のApplied Energistics 2で、自動クラフトと在庫更新を軽くするMODです。3.0.0では、注文残数・在庫・出力待ちを `BigInteger` で正確に扱う統合クラフトエンジンを導入しました。

## 3.0.2 の任意連携

Forge 1.20.1 用。設定ファイルを置かなくても起動時に自動判定します。JAR のファイル名は問いません。
`latest.log` の `ACO compat` 行に、Forge が読み込んだ Mod ID、バージョン、機能名、ON/OFF と無効理由が出ます。
無関係なメソッドやデバッグ行番号が変わっても、対象部分が一致すれば有効です。搬入や在庫の意味を変え得る処理が変わった場合は、その機能だけ元の処理に任せます。

- ExtendedAE 1.4.17 以降では、本体に Matrix 用の入力キャッシュがあるため `MatrixInputsMixin` が自動で切れます。回路スライサーと刻印機は別々に判定します。
- AdvancedAE プロバイダへの方向指定加工パターン（`AdvProcessingPattern`）の投入は、確実に丸ごと入る copy を 1 回の呼び出しでまとめて渡します。どの隣接機械に何 copy 入るか（ラウンドロビン）、各入力をパターンが指定する面に入れること、各面の数量・`sendList`・`sendDirection`・`directionMap`・`roundRobinIndex`・ロック状態は、本体の `pushPattern` を 1 copy ずつ呼んだ場合と同じです。複数の面が 1 つの在庫を共有する場合、その中のスロット並びは変わることがあります。残りの copy は本体の投入で続けます。共有在庫で見積もりより入らなかった分は本体と同じく送信待ちに積み、失われません。最初の 1 copy で型の違うキーが互いの空きを使うこと（1 つの容量やどのキーでも入るスロットの共有）が分かった搬入先は、本体と同じく 1 copy ずつ投入します。`AdvDirectionalBatchMixin=false`（または `advanced_ae=false`）で停止できます。
- AdvancedAE の量子コンピュータとの連携（Accessor 3 個を含む 11 個の Mixin）は、対象クラスの形を起動時に検査し、すべて合うときだけ 11 個まとめて当てます。形の違う版では 1 つも当てず、量子コンピュータは AdvancedAE 自身のクラフトのまま起動します。`advanced_ae=false` でも止まります。
- 組立マトリックスへの作業台パターン投入は、1 回の呼び出しで複数 copy をまとめて渡します。どの Crafter・スレッドに何 copy 入るかは本体の `pushPattern` を 1 copy ずつ呼んだ場合と同じで、スレッド数・速度・電力・出力・残存アイテムの扱いは変えません。1.4.17 未満は `MatrixBatchMixin`・`MatrixClusterMixin`・`MatrixCrafterMixin`・`MatrixThreadMixin` の 4 つ（1 つを `false` にすると 4 つとも停止）、1.4.17 以降は `MatrixNativeBatchMixin` を使います。代替キー・残存アイテム・パターン以外のキーを含む投入は 1 copy ずつの投入に戻ります。
- Mekanism の搬出面の判定（`MekOutputsMixin`）は既定で無効です。単体の A/B 計測で短縮を確認する場合だけ `MekOutputsMixin=true` で有効にします。有効時も Mekanism 本体の `ConfigInfo` で向きが分かる場合に限り、機械の向きと面設定の現在値から搬出先を求めます。ApoEx が対応版なら、各機械の処理後に機械への参照を消してスレッド内の空き枠を再利用します。
- GTCEu の ME パターンバッファは、受け入れる量に上限がありません。コプロセッサの多い CPU で大量に注文すると、1 回分ずつの搬入が 1 tick の中で何分も続き、サーバーが強制終了されることがありました。ACO は、バッファ自身の搬入 1 回で全部渡します。結果は 1 回分ずつ渡した場合と同じです。これを継承した追加 Mod のバッファ（GTMUtils、GT Extra）にも対応し、独自の処理があるものは 1 回分ずつ渡します。`compat.gtceu.bufferBatch=false` で停止できます。パターンの一覧を返す前に読み直すだけの追加 Mod のプロバイダー（InsaneAE）にも、AE2 のプロバイダーと同じくまとめて搬入します。
- GTCEu のレシピ判定では、標準のアイテム・液体・EU が持つ固定の分離判定を再利用します。キーの入れ替えは毎回確認します。元の参照処理を継承する AE2 パターンバッファにも適用します。それ以外の能力が混ざった機械は、最初の確認でその機械を元の実装に戻し、以後は確認を繰り返しません。
- 搬入先の面設定・カバー・向きの変更を確認できないときは、その機械への直接搬入を使いません。AE2 の通常搬入は利用できます。
- AE2 本体のパターン検索（`getCraftingFor`）は、出力キーごとの優先度順の並べ替えを、プロバイダの追加・削除・更新があったときだけ行います（AE2 本家 #9000 相当）。返すパターンの並び・要素・変更不可のリスト・空キーの戻り値は本体と同じです。対象クラスの形が想定と違う AE2 では自動で切れます。`CraftingSortOnceMixin=false`（または `craftingSortOnce=false`）で停止できます。
- Bigger Stacks のようにスタック数を増やす Mod があると、Mekanism のファクトリは自動振り分けで材料を失うことがあります。スロットの中身がそのアイテムのスタック数を超えたとき、または合計が約 21 億個を超えたときだけ、ACO が個数を変えずに配り直します（`MekFactorySortMixin`）。それ以外は Mekanism の振り分けのままです。`compat.mekanism.factorySort=false` で停止できます。レーン数に上限はなく、256 レーン級の追加ファクトリでも働きます。
- [Bigger Stacks Long](https://github.com/syarukasu/biggerstacks-long) があると、パターンプロバイダーのまとめ搬入は、スロットが本当に入る数（最大 9,223,372,036,854,775,807）を読み、1 回のクラフトで使うアイテムごとに別のスロットを割り当てます。この Mod が答えないスロットは今までどおりに数えます。
- GTCEu の機械は、同じ液体を1つの入力タンクにしか受け取りません。1回分がタンク1つに入らないレシピでは、AE2 はそのタンクだけを満たして残りをプロバイダに残し、機械は動きません。1回分がタンク1つには入らず、機械やハッチの全タンクになら入る場合に限り、空いているタンクへ分けて丸ごと入れます。今入りきらなければ、途中まで入れずに空くのを待ちます。タンク1つに入るレシピの入れ方は変わりません。搬入面にカバーが付いた機械と、AdvancedAE のプロバイダは対象外です。`compat.gtceu.splitTanks=false` で停止できます。

任意機能の停止は、インスタンスの `config/ae2_crafting_optimizer-compat.properties` に以下のように記入して再起動します。省略、`auto`、`true` はいずれも自動判定です。`false` で機能を止められます。

```properties
# Disable only the ApoEx integration. Other settings stay automatic.
ApoExTileContextMixin=false
expatternprovider=auto
mekanism=auto
gtceu=auto
```

A/B 比較では、Mod 単位のキーを `false` にした構成と既定構成を同じワールドで計測してください。Mod 単位には `expatternprovider`（旧名 `extendedae` も可）、`extendedae_plus`、`ae2_overclocked`、`crazyae2addons`、`storagedrawers`、`mbd2`、`mekanism`、`apoex`、`gtceu` を使えます。個別にはログの Mixin 名、機械の直接搬入だけには `mekanism.target`、`gtceu.target` を使えます。数量や並列度の設定はここでは変更しません。

## 3.0.0の変更点

- **クラフト実行**。対応する加工パターンでは、素材の引当・抽出・搬入をまとめて処理します。素材待ちのタスクは関係する在庫が変わったときに再評価します。コプロセッサは元の設定で動作します。
- **大口注文**。数量欄と確認画面で `10^21` や `1e21` などの式を使えます。最大 `10^1024` までの注文数量を通信でも正確に保持します。AE2標準の入力範囲を超える注文には、クライアントとサーバーの両方にACOが必要です。
- **在庫更新**。対応セルやサブネットは変更されたキーだけを台帳に反映します。変更を追跡できないマウントは通常の列挙経路を使います。ファジー検索で使う `AEItemKey` の境界値も再利用します。
- **CPUへの返却**。待機キー索引で不要なCPU探索を省き、待機状態を把握できるCPUには直接配送します。追跡できないCPU、互換性を確認できないMixin、Overloadの保留がある場合は通常経路を使います。
- **互いに作り合えるレシピ**。「インゴット→ブロック」と「ブロック→インゴット」、「気体→液体」と「液体→気体」のように両方向のレシピがあると、AE2 では作れる注文が「不足」になることがありました。注文に必要な向きを選んで計画します。一周すると材料が増える組み合わせでは、AE2 と結果が違うことがあります。
- **開始前に在庫が変わった注文**。計画の後に在庫が減って材料が足りなくなった注文は、開始するときに今の在庫で計画し直します。計画に 0.5 秒より長くかかった注文はサーバーを止めてしまうため、確認画面から開始したときに、残っている材料を先に確保し、ゲームと並行して計画し直してから、確保した材料で自動的に開始します。もう作れない場合や、画面を閉じるか戻った場合は、すべてネットワークに戻します。確認画面で 2,147,483,647 を超える数を頼んだ注文は、計画にかかった時間に関係なく、同じように確保して計画し直します。入りきらない分と、確保中にサーバーが止まった分は `/aco returns` に表示され、自動で戻ります。

## 止まったクラフトの原因を調べる

`/aco stuck <座標>` は、そのネットワークで ACO が動かしている注文のうち、止まっている工程を表示します。`/aco stuck <座標> <ジョブID>` は 1 件だけを詳しく表示します。権限レベル 2 が必要です。原因（プロバイダなし、機械が満杯、完成品待ちなど）、アイテム名、残り数、プロバイダと機械の座標が出ます。座標をクリックすると、移動用のコマンドがチャット欄に入ります。同じ内容をアドオンから読むには、`AcoV5.api()` の `diagnoseGrid`、`diagnoseCpu`、`diagnoseJob` を使います。

## アドオンとの連携

API v5は、クラスタ容量、出力台帳、一括搬入、計画方針の4つの連携契約を提供します。Contract 3の `AcoBatchTargetSpi` は適格性・容量照会・準備・コミットを分離します。ブロッキングやクラフトロックの切り替えで搬入先が適格性を失った場合は、接続を再判定して通常の搬入へ戻れます。

- [Advanced Quantum Engineering](https://github.com/syarukasu/advanced-quantum-engineering) 3.0.0はAPI v5で容量を連携し、3種類の量子コアを1×1×1の単体設置で登録できます。
- ACO v5連携パッチを含むInsaneAE 1.1.4は、加工パターンプロバイダをContract 3へ登録できます。
- [AE2 Patterns](https://github.com/syarukasu/ae2-patterns)はContract 4へ複合パターンの配分を登録します。端末などの通常の注文でも、固定比率（STRICT）の配分に従って計画します。複合パターンそのものは作れるレシピとして数えません。
- [AE2 Machines](https://github.com/syarukasu/ae2-machines)は工場セルの機械をContract 3へ登録します。セルの外のプロバイダへは、AE2 Machinesが入っていても一括で搬入します。
- ExtendedAE PlusのInfinityセルや、対応する追跡可能なストレージは、在庫台帳に変更を反映できます。ExtendedAE Plus 1.5.1〜1.5.3（セルが行を直接保持、`InfinityEarlyCellTrackingMixin`）、1.5.4〜1.6.2（`BigInteger` のマップ 1 つ）、1.6.3 以降（行を `longAmounts` と `bigAmounts` に分けて保持）のそれぞれに対応します。1.5.4〜1.6.2 は `InfinityCellTrackingMixin` と `InfinityStorageManagerGenMixin`、1.6.3 以降は `InfinitySplitCellTrackingMixin` と `InfinitySplitStorageManagerGenMixin` です。起動時に対象クラスの形を検査して当てる組を決めます。どの形にも合わない版では何も当てず、セルは ExtendedAE Plus 本来の列挙のまま、ゲームは通常どおり起動します。組の一方を `false` にすると 2 つとも止まり、`extendedae_plus=false` ですべて止まります。

### ほかの Mod の Mixin との共存

ACO は、相手の Mod の版や Mixin の名前ではなく、実際に適用された Mixin がどのメソッドを変えるかを見て、高速経路を使うかどうかを決めます。

- **CPU ロジック**。ほかの Mod が AE2 や AdvancedAE の CPU ロジックに処理を入れている場合、注文の開始と終了は AE2 本来のコードを通り、その Mod の処理もすべて動きます。実行は統一エンジンが受け持ち、CPU のジョブとタスクはほかの Mod から AE2 と同じ形で見えます。その Mod 独自の計画で始まる注文（材料不足のまま始め、あとから手で補うクラフトなど）、NeoECOAE のプロバイダを使う注文（NeoECOAE 本来の経路と同じ量をまとめて渡します）、AE2 Utility の NBT カードを使う注文と計画も、統一エンジンが受け持ちます。CPU 側に残すのは、搬入ループを自前で動かす未知の Mod のプロバイダを使う注文だけです。
- **パターンプロバイダ**。`pushPattern` に入る処理のうち、ExtendedAE Plus、Modern AE2 Additions、Programmed Circuit Card、Expanded AE、NeoECOAE、AE2 Utility のものは内容を確認済みです。まとめて搬入する分の最初と最後の 1 回は本来の `pushPattern` を通し、間だけを一括で搬入します。確認していない処理があるときは 1 回ずつ搬入します。
- **合成済みパターンの保存**。ほかの Mod が複数回分をまとめたパターンは、再読込後も残りの回数どおりに作ります。

## 導入

Minecraft **1.20.1**、**Forge 47.4.18以上**、**Java 17以上**、**AE2 Forge 15.4.10以上の1.20.1向けビルド**が必要です。ビルド検証はAE2 15.4.10で行いました。リリースから `aco3.0.15_1.20.1.jar` を取得し、`mods/` に入れてください。大口注文画面を使う場合は、サーバーとクライアントに同じ版を入れてください。

## 実測と既知の制限

隔離サーバーでQIO Drive Supermassiveを1,000個新規注文した試行では、未処理パターンが **1,230ティックで1,413,428回分** 減りました。対照は **1,217ティックで584,514回分** でした。Sparkで集計したAE2・ACO対象経路の合計は **13.20から11.29 ms/tick** に下がりました。計測終了時点の完成品残数は両方とも1,000個です。

**注文に使える出力:** パターンの出力が複数ある場合、AE2は一番上の出力だけを「作れるもの」として扱います。ACOは2番目以降のアイテム・液体・ガスも、注文と計画に使います。その品を一番上に持つパターンが先で、足りない分だけ副産物のパターンを使います。材料として入れた分が返ってくるだけの品（型や触媒）は対象外です。`craftingByproducts=false` で停止できます。

**クラフトCPUの容量:** 必要な容量はAE2と同じ式で計算します（品ごとの量、作る回数、容器の返却、クラフトツリーの節ごとに8バイト）。節が約105万、または深さが256段を超えるツリーだけは、品ごとに1つとして数えます。

**AE2との意図的な差:** クラフトCPUを壊したとき、AE2はアイテムとして落とせる分だけ落とし、残り（液体、落とす上限を超えたアイテム、longを超える分）は消えます。ACOはその残りを返却ストアに保持し、後でネットワークへ戻すので失われません。

検証したパックでは、既存アドオンのMixin適用失敗が4件残っています。Thunderbolt 2.0.0-beta.2環境では旧Overload照会クラスを解決できず、該当経路の `insertIntoCpus` は通常処理に委譲されました。計測値はこのパックと負荷での結果です。

## ビルド

```powershell
.\gradlew.bat clean check build
```

`check` でCheckstyle、PMD、SpotBugs、Mixinターゲットと非起動fixtureを検証します。実パック向けのターゲット検査には、該当するExtendedAE PlusのJARを `libs/` に配置してください（そのJARの形で選ばれる組だけを照合します）。ExtendedAE本体のJAR（`ExtendedAE*.jar`）を置くと、組立マトリックスのバッチ投入の指紋も照合します。配布用JARは `build/distributions/3.0.15/aco3.0.15_1.20.1.jar` です。

ライセンスは [LGPL-3.0-only](LICENSE) です。第三者への帰属表示は [NOTICE.md](NOTICE.md) に記載しています。
