package id.shabrr.widgetskrip

object Examples {
    val all: List<Pair<String, String>> = listOf(
        "Tugas Harian" to """
const widget = {
  meta: {name: "Tugas Harian", size: "large", refreshMinutes: 60, secrets: []},
  state: {tugas: []},
  render(ctx) {
    const t = ctx.state.tugas;
    const selesai = t.filter(x => x.done).length;
    const teks = ctx.widget.dark ? "#F5F5F5" : "#111111";
    return {
      type: "column", width: "fill", height: "fill", padding: 16, cornerRadius: 24,
      background: ctx.widget.dark ? "#161616" : "#FFFFFF",
      children: [
        {type: "row", width: "fill", children: [
          {type: "canvas", width: 56, height: 56, viewWidth: 100, viewHeight: 100, shapes: [
            {shape: "circle", cx: 50, cy: 50, r: 42, stroke: "#33888888", strokeWidth: 10},
            {shape: "arc", cx: 50, cy: 50, r: 42, start: -90, sweep: t.length ? 360 * selesai / t.length : 0, stroke: "#2E9E5B", strokeWidth: 10, cap: "round"}
          ]},
          {type: "text", text: selesai + " / " + t.length, fontSize: 22, fontWeight: "bold", color: teks, weight: true, padding: 12},
          {type: "button", text: "+", onClick: {action: "tambah"}}
        ]},
        t.length
          ? {type: "list", width: "fill", weight: true, children: t.slice(0, 50).map((x, i) => (
              {type: "checkbox", text: x.judul, checked: x.done, onClick: {action: "centang", args: {i: i}}}
            ))}
          : {type: "text", text: "Belum ada tugas", color: teks}
      ]
    };
  },
  actions: {
    tambah() { return [{type: "input", label: "Tugas baru", keyboard: "text", then: "simpan"}]; },
    simpan(ctx, args) { if (args.value) ctx.state.tugas.push({judul: args.value, done: false}); return []; },
    centang(ctx, args) { const x = ctx.state.tugas[args.i]; if (x) x.done = !x.done; return []; },
    onNewDay(ctx) { ctx.state.tugas = ctx.state.tugas.filter(x => !x.done); return []; },
    onShare(ctx, args) { if (args.text) ctx.state.tugas.push({judul: args.text, done: false}); return []; }
  }
};
""".trimIndent(),
        "Penghitung Air" to """
const widget = {
  meta: {name: "Penghitung Air", size: "small", refreshMinutes: 60, secrets: []},
  state: {gelas: 0},
  render(ctx) {
    return {type: "column", width: "fill", height: "fill", padding: 16, cornerRadius: 24,
      background: "#0B4F6C", children: [
        {type: "text", text: ctx.state.gelas + " / 8 gelas", fontSize: 24, fontWeight: "bold", color: "#FFFFFF"},
        {type: "progress", value: ctx.state.gelas, max: 8, color: "#7FD1F0", background: "#14506B"},
        {type: "button", text: "+ Minum", onClick: {action: "minum"}}
      ]};
  },
  actions: {
    minum(ctx) { ctx.state.gelas = Math.min(8, ctx.state.gelas + 1); return []; },
    onNewDay(ctx) { ctx.state.gelas = 0; return []; }
  }
};
""".trimIndent(),
        "Jam dan Baterai" to """
const widget = {
  meta: {name: "Jam dan Baterai", size: "medium", refreshMinutes: 15, secrets: []},
  state: {},
  render(ctx) {
    const gelap = ctx.widget.dark;
    return {type: "column", width: "fill", height: "fill", padding: 16, cornerRadius: 24,
      background: gelap ? "#161616" : "#FFFFFF", children: [
        {type: "clock", format: "HH:mm"},
        {type: "text", text: "Baterai " + ctx.device.battery + "%" + (ctx.device.charging ? " (mengisi)" : ""),
         fontSize: 16, color: gelap ? "#F5F5F5" : "#111111"},
        {type: "progress", value: ctx.device.battery, max: 100, color: "#2E9E5B", background: "#888888"}
      ]};
  },
  actions: {}
};
""".trimIndent(),
    )
}
