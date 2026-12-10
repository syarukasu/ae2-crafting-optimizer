> このブランチは ACO 3.0.0 の Minecraft 1.21.1 / NeoForge 移植です。Forge 1.20.1 版は main を参照してください。

# AE2 Crafting Optimizer (ACO)

[English](README.md) · [リリース一覧](https://github.com/syarukasu/ae2-crafting-optimizer/releases)

ACOは、Minecraft 1.20.1 Forge版のApplied Energistics 2で、自動クラフトと在庫更新を軽くするMODです。3.0.0では、注文残数・在庫・出力待ちを `BigInteger` で正確に扱う統合クラフトエンジンを導入しました。

## 3.0.0の変更点

- **クラフト実行**。対応する加工パターンでは、素材の引当・抽出・搬入をまとめて処理します。素材待ちのタスクは関係する在庫が変わったときに再評価します。コプロセッサは元の設定で動作します。
- **大口注文**。数量欄と確認画面で `10^21` や `1e21` などの式を使えます。最大 `10^1024` までの注文数量を通信でも正確に保持します。AE2標準の入力範囲を超える注文には、クライアントとサーバーの両方にACOが必要です。
- **在庫更新**。対応セルやサブネットは変更されたキーだけを台帳に反映します。変更を追跡できないマウントは通常の列挙経路を使います。ファジー検索で使う `AEItemKey` の境界値も再利用します。
- **CPUへの返却**。待機キー索引で不要なCPU探索を省き、待機状態を把握できるCPUには直接配送します。追跡できないCPU、互換性を確認できないMixin、Overloadの保留がある場合は通常経路を使います。

## アドオンとの連携

API v5は、クラスタ容量、出力台帳、一括搬入、計画方針の4つの連携契約を提供します。Contract 3の `AcoBatchTargetSpi` は適格性・容量照会・準備・コミットを分離します。ブロッキングやクラフトロックの切り替えで搬入先が適格性を失った場合は、接続を再判定して通常の搬入へ戻れます。

- [Advanced Quantum Engineering](https://github.com/syarukasu/advanced-quantum-engineering) 3.0.0はAPI v5で容量を連携し、3種類の量子コアを1×1×1の単体設置で登録できます。
- ACO v5連携パッチを含むInsaneAE 1.1.4は、加工パターンプロバイダをContract 3へ登録できます。
- ExtendedAE PlusのInfinityセルや、対応する追跡可能なストレージは、在庫台帳に変更を反映できます。

## 導入

Minecraft **1.21.1**、**NeoForge 21.1.247 以上**、**Java 21**、**AE2 19.2.17**（検証に使用した版）が必要です。ビルド成果物の `aco3.0.0_1.21.1.jar` を `mods/` に入れてください。大口注文画面を使う場合は、サーバーとクライアントに同じ版を入れてください。

Infinity セルの高速経路は ExtendedAE Plus 1.5.5 が対象です。ほかの版では ExtendedAE Plus 自身の在庫処理を使います。

## 実測と既知の制限

隔離サーバーでQIO Drive Supermassiveを1,000個新規注文した試行では、未処理パターンが **1,230ティックで1,413,428回分** 減りました。対照は **1,217ティックで584,514回分** でした。Sparkで集計したAE2・ACO対象経路の合計は **13.20から11.29 ms/tick** に下がりました。計測終了時点の完成品残数は両方とも1,000個です。

検証したパックでは、既存アドオンのMixin適用失敗が4件残っています。Thunderbolt 2.0.0-beta.2環境では旧Overload照会クラスを解決できず、該当経路の `insertIntoCpus` は通常処理に委譲されました。計測値はこのパックと負荷での結果です。

## ビルド

```powershell
.\gradlew.bat clean check build
```

`check` でCheckstyle、PMD、SpotBugs、Mixinターゲットと非起動fixtureを検証します。実パック向けのターゲット検査には、該当するExtendedAE PlusのJARを `libs/` に配置してください。配布用JARは `build/distributions/3.0.0/aco3.0.0_1.20.1.jar` です。

ライセンスは [LGPL-3.0-only](LICENSE) です。第三者への帰属表示は [NOTICE.md](NOTICE.md) に記載しています。
