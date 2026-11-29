// 予測と実績の折れ線グラフ。データは同じサーバーの参照用 API から取る。
(function () {
  "use strict";
  const canvas = document.getElementById("chart");
  if (!canvas || typeof Chart === "undefined") {
    return; // グラフのライブラリが読めなくても、下の表で数値は見られる
  }
  const date = canvas.dataset.date;

  fetch(`/api/v1/forecasts/${encodeURIComponent(date)}`, { headers: { Accept: "application/json" } })
    .then((res) => {
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      return res.json();
    })
    .then((day) => {
      const labels = day.slots.map((s) => s.start);
      const series = (key) => day.slots.map((s) => s[key]);
      const narrow = window.matchMedia("(max-width: 600px)").matches;
      new Chart(canvas, {
        type: "line",
        data: {
          labels,
          datasets: [
            { label: "実績", data: series("actual"), borderColor: "#1f2937", borderWidth: 2.5, pointRadius: 0 },
            { label: "本サービスの予測", data: series("model"), borderColor: "#2563eb", borderWidth: 2, pointRadius: 0 },
            { label: "東京電力の予測（参考）", data: series("tepcoForecast"), borderColor: "#d97706",
              borderWidth: 1.5, borderDash: [6, 4], pointRadius: 0 },
            { label: "1週間前の値", data: series("baselineLag7"), borderColor: "#9ca3af",
              borderWidth: 1, borderDash: [2, 3], pointRadius: 0 },
          ],
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          spanGaps: false,
          interaction: { mode: "index", intersect: false },
          plugins: {
            legend: { position: narrow ? "bottom" : "top", labels: { boxWidth: 14 } },
            tooltip: { callbacks: { label: (c) => `${c.dataset.label}: ${c.parsed.y ?? "-"} 万kW` } },
          },
          scales: {
            x: { ticks: { maxTicksLimit: narrow ? 6 : 12 } },
            y: { title: { display: !narrow, text: "万kW" } },
          },
        },
      });
    })
    .catch((err) => {
      canvas.replaceWith(Object.assign(document.createElement("p"), {
        className: "note", textContent: `グラフを表示できませんでした（${err.message}）。表で数値を確認できます。`,
      }));
    });
})();
