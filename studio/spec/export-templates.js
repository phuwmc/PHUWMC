// Writes every Hologram Animator template as the plugin file it exports to.
// The plugin's unit tests read them, so editor output and plugin parser stay compatible.
// Run: node studio/spec/export-templates.js   (CI checks the output is up to date)
const fs = require("fs"), path = require("path");
global.window = {};
require("../hologram-animator/model.js");
const M = window.HoloModel;
// Templates use random clip ids; exportDoc drops them, so output is stable.
for (const t of M.TEMPLATES) {
  const file = path.join(__dirname, "templates", t.id + ".json");
  fs.writeFileSync(file, M.stringify(M.exportDoc(t.make())));
}
console.log("wrote " + M.TEMPLATES.length + " templates");
