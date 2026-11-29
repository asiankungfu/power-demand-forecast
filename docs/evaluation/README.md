# 評価

`report.md` と `metrics.json` は、実データから次のコマンドで自動生成する。手で数字を書き換えない。

```bash
cd ml
python -m forecast_ml.cli fetch    # 取得（取得済みはスキップ）
python -m forecast_ml.cli build    # 学習用の表を作る
python -m forecast_ml.cli report   # 評価して report.md / metrics.json を作る
python -m forecast_ml.cli export   # 本番用モデルと Java 照合用データを書き出す
```

評価の方法は `docs/design.md` の 3.3 を参照。
