"use strict";

// M42: Weditor's stylesheet as the browser gets it. web/style.css lists the files of web/css as @import lines, and the
// plugin (StyleSheet.java) sends them as one; the mock server, the public Wiki's build and the checks do the same here.
const fs = require("fs");
const path = require("path");

function styleSheet(web) {
  return fs.readFileSync(path.join(web, "style.css"), "utf8")
    .replace(/^@import "(css\/[a-z][a-z0-9-]*\.css)";[ \t]*\r?\n?/gm, (line, name) => fs.readFileSync(path.join(web, name), "utf8"));
}

module.exports = { styleSheet };
