/* PHUWMC Creator Studio - pixel library shared by every tool.
   Pixel buffers, colour fills, pixel fonts, the icon library and layer effects.
   Plain script (no modules) so the Studio runs by double-clicking index.html. */
(function () {
  "use strict";
  const PX = (window.PX = {});

  /* ---------------- Colours ---------------- */
  PX.rgba = function (hex, alpha) {
    let h = String(hex || "#000000").replace("#", "");
    if (h.length === 3) h = h.split("").map((c) => c + c).join("");
    const v = parseInt(h.slice(0, 6), 16) || 0;
    const a = h.length === 8 ? parseInt(h.slice(6, 8), 16) : alpha == null ? 255 : alpha;
    return [(v >> 16) & 255, (v >> 8) & 255, v & 255, a];
  };
  PX.hex = (c) => "#" + c.slice(0, 3).map((v) => v.toString(16).padStart(2, "0")).join("");
  PX.mix = (a, b, t) => [0, 1, 2, 3].map((i) => Math.round(a[i] + (b[i] - a[i]) * t));
  PX.lighten = (c, t) => PX.mix(c, [255, 255, 255, c[3]], t);
  PX.darken = (c, t) => PX.mix(c, [0, 0, 0, c[3]], t);

  /** fill = {type:"solid", colors:["#fff"]} or {type:"gradient", dir:"h"|"v"|"d", colors:[a,b,c...]} */
  PX.fillAt = function (fill, x, y, w, h) {
    const cols = (fill && fill.colors && fill.colors.length ? fill.colors : ["#ffffff"]).map((c) => PX.rgba(c));
    if (!fill || fill.type !== "gradient" || cols.length === 1) return cols[0];
    let t = fill.dir === "v" ? (h > 1 ? y / (h - 1) : 0) : fill.dir === "d" ? (w + h > 2 ? (x + y) / (w + h - 2) : 0) : (w > 1 ? x / (w - 1) : 0);
    t = Math.max(0, Math.min(1, t)) * (cols.length - 1);
    const i = Math.min(cols.length - 2, Math.floor(t));
    return PX.mix(cols[i], cols[i + 1], t - i);
  };

  /* ---------------- Pixel buffer ---------------- */
  class Buffer {
    constructor(w, h, data) {
      this.w = Math.max(1, w | 0);
      this.h = Math.max(1, h | 0);
      this.data = data || new Uint8ClampedArray(this.w * this.h * 4);
    }
    inside(x, y) { return x >= 0 && y >= 0 && x < this.w && y < this.h; }
    get(x, y) { if (!this.inside(x, y)) return [0, 0, 0, 0]; const i = (y * this.w + x) * 4, d = this.data; return [d[i], d[i + 1], d[i + 2], d[i + 3]]; }
    alpha(x, y) { return this.inside(x, y) ? this.data[(y * this.w + x) * 4 + 3] : 0; }
    set(x, y, c) { if (!this.inside(x, y)) return; const i = (y * this.w + x) * 4, d = this.data; d[i] = c[0]; d[i + 1] = c[1]; d[i + 2] = c[2]; d[i + 3] = c[3]; }
    /** Draws c over the existing pixel (normal alpha blending). */
    blend(x, y, c, opacity) {
      if (!this.inside(x, y)) return;
      const a = (c[3] / 255) * (opacity == null ? 1 : opacity);
      if (a <= 0) return;
      const i = (y * this.w + x) * 4, d = this.data, da = d[i + 3] / 255, oa = a + da * (1 - a);
      if (oa <= 0) return;
      for (let k = 0; k < 3; k++) d[i + k] = Math.round((c[k] * a + d[i + k] * da * (1 - a)) / oa);
      d[i + 3] = Math.round(oa * 255);
    }
    clone() { return new Buffer(this.w, this.h, new Uint8ClampedArray(this.data)); }
    /** Copy of this buffer at a new size; existing pixels keep their top-left position. */
    resized(w, h, ox, oy) {
      const b = new Buffer(w, h);
      ox = ox | 0; oy = oy | 0;
      for (let y = 0; y < this.h; y++) for (let x = 0; x < this.w; x++) { const a = this.alpha(x, y); if (a) b.set(x + ox, y + oy, this.get(x, y)); }
      return b;
    }
    /** Draws another buffer on top at (ox, oy). */
    draw(src, ox, oy, opacity) {
      for (let y = 0; y < src.h; y++) for (let x = 0; x < src.w; x++) { const c = src.get(x, y); if (c[3]) this.blend(x + ox, y + oy, c, opacity); }
    }
    bounds() {
      let x0 = this.w, y0 = this.h, x1 = -1, y1 = -1;
      for (let y = 0; y < this.h; y++) for (let x = 0; x < this.w; x++) if (this.alpha(x, y)) { x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x); y1 = Math.max(y1, y); }
      return x1 < 0 ? null : { x: x0, y: y0, w: x1 - x0 + 1, h: y1 - y0 + 1 };
    }
    crop(r) { const b = new Buffer(r.w, r.h); for (let y = 0; y < r.h; y++) for (let x = 0; x < r.w; x++) b.set(x, y, this.get(r.x + x, r.y + y)); return b; }
    toCanvas(scale) {
      scale = scale || 1;
      const c = document.createElement("canvas");
      c.width = this.w; c.height = this.h;
      c.getContext("2d").putImageData(new ImageData(new Uint8ClampedArray(this.data), this.w, this.h), 0, 0);
      if (scale === 1) return c;
      const s = document.createElement("canvas");
      s.width = this.w * scale; s.height = this.h * scale;
      const x = s.getContext("2d"); x.imageSmoothingEnabled = false; x.drawImage(c, 0, 0, s.width, s.height);
      return s;
    }
    toDataURL() { return this.toCanvas().toDataURL("image/png"); }
    static fromImage(img) {
      const c = document.createElement("canvas"); c.width = img.width; c.height = img.height;
      const x = c.getContext("2d"); x.drawImage(img, 0, 0);
      return new Buffer(img.width, img.height, x.getImageData(0, 0, img.width, img.height).data);
    }
  }
  PX.Buffer = Buffer;
  PX.loadImage = (src) => new Promise((res, rej) => { const i = new Image(); i.onload = () => res(i); i.onerror = () => rej(new Error("Not a readable image")); i.src = src; });
  PX.bufferFromDataURL = async (src) => Buffer.fromImage(await PX.loadImage(src));

  /* ---------------- Fonts ---------------- */
  // Standard: an original 5x7 font. Each glyph is 7 rows of 2 hex digits (5 bits, left = 16).
  const STANDARD = {A:"0e1111111f1111",B:"1e11111e11111e",C:"0e11101010110e",D:"1c12111111121c",E:"1f10101e10101f",F:"1f10101e101010",G:"0e11101711110f",H:"1111111f111111",I:"0e04040404040e",J:"07020202021 20c",K:"11121418141211",L:"1010101010101f",M:"111b1515111111",N:"11111915131111",O:"0e11111111110e",P:"1e11111e101010",Q:"0e11111115120d",R:"1e11111e141211",S:"0f10100e01011e",T:"1f040404040404",U:"1111111111110e",V:"1111111111 0a04",W:"1111111515150a",X:"11110a040a1111",Y:"1111110a040404",Z:"1f01020408101f",
a:"00000e010f110f",b:"10101619111 11e",c:"00000e1010110e",d:"01010d1311110f",e:"00000e111f100e",f:"0609081c080808",g:"000f11110f010e",h:"10101619111111",i:"0400 0c0404040e",j:"02000602021 20c",k:"10101214181412",l:"0c04040404040e",m:"00001a15151111",n:"00001619111111",o:"00000e1111110e",p:"00001e111e1010",q:"00000d130f0101",r:"00001619101010",s:"00000e100e011e",t:"08081c08080906",u:"0000111111130d",v:"0000111111 0a04",w:"0000111115150a",x:"0000110a040a11",y:"00001111 0f010e",z:"00001f0204081f",
0:"0e111315191 10e",1:"040c040404040e",2:"0e110102040 81f",3:"1f020402011 10e",4:"02060a121f0202",5:"1f101e0101110e",6:"0608101e11110e",7:"1f010204080808",8:"0e11110e11110e",9:"0e11110f01020c",
"!":"04040404000004","?":"0e110102040004",".":"00000000000c0c",",":"000000000c0408",":":"000c0c000c0c00",";":"000c0c000c0408","-":"0000001f000000","_":"0000000000001f","+":"0004041f040400","[":"0e08080808080e","]":"0e02020202020e","(":"02040808080402",")":"08040202020408","/":"00010204081000","#":"0a0a1f0a1f0a0a","*":"0004150e150400","&":"0c121408151 20d","'":"0c040800000000",'"':"0a0a0a00000000","<":"02040810080402",">":"08040201020408","=":"00001f001f0000","|":"04040404040404","%":"18190204081303","$":"040f140e051e04","@":"0e11010d15150e","^":"040a1100000000","~":"000008150200 00"};
  // Small: an original 3x5 font (rows are 3-bit masks, left = 4). Lowercase uses capitals.
  const SMALL = {A:[2,5,7,5,5],B:[6,5,6,5,6],C:[3,4,4,4,3],D:[6,5,5,5,6],E:[7,4,6,4,7],F:[7,4,6,4,4],G:[3,4,5,5,3],H:[5,5,7,5,5],I:[7,2,2,2,7],J:[1,1,1,5,2],K:[5,5,6,5,5],L:[4,4,4,4,7],M:[5,7,7,5,5],N:[6,5,5,5,5],O:[2,5,5,5,2],P:[6,5,6,4,4],Q:[2,5,5,6,3],R:[6,5,6,5,5],S:[3,4,2,1,6],T:[7,2,2,2,2],U:[5,5,5,5,7],V:[5,5,5,5,2],W:[5,5,7,7,5],X:[5,5,2,5,5],Y:[5,5,2,2,2],Z:[7,1,2,4,7],
    0:[7,5,5,5,7],1:[2,6,2,2,7],2:[6,1,2,4,7],3:[6,1,2,1,6],4:[5,5,7,1,1],5:[7,4,6,1,6],6:[3,4,7,5,7],7:[7,1,1,2,2],8:[7,5,7,5,7],9:[7,5,7,1,6],
    "!":[2,2,2,0,2],"?":[6,1,2,0,2],".":[0,0,0,0,2],",":[0,0,0,2,4],":":[0,2,0,2,0],"-":[0,0,7,0,0],"+":[0,2,7,2,0],"_":[0,0,0,0,7],"[":[6,4,4,4,6],"]":[3,1,1,1,3],"(":[1,2,2,2,1],")":[4,2,2,2,4],"/":[1,1,2,4,4],"'":[2,2,0,0,0],"&":[2,5,2,5,3],"#":[5,7,5,7,5],"*":[5,2,5,0,0],"=":[0,7,0,7,0],"<":[1,2,4,2,1],">":[4,2,1,2,4],"|":[2,2,2,2,2]};

  // Small capitals and superscript digits (shared/mc-extra-glyphs.js, loaded before this file when a page uses them).
  if (window.MC_EXTRA_GLYPHS) {
    for (const ch in window.MC_EXTRA_GLYPHS) {
      const g = window.MC_EXTRA_GLYPHS[ch], rows = [0, 0, 0, 0, 0, 0, 0];
      const bottom = 6 - Math.max(0, g.y); // the 7-row font has no room below the baseline: a tail moves up
      const lines = g.y < 0 ? g.rows.slice(0, g.rows.length + g.y) : g.rows;
      lines.forEach((r, i) => { const at = bottom - (lines.length - 1 - i); if (at >= 0) rows[at] = [...r].reduce((v, c, j) => v | (c === "#" ? 1 << (4 - j) : 0), 0); });
      STANDARD[ch] = rows.map((v) => v.toString(16).padStart(2, "0")).join("");
    }
  }

  function buildFont(table, rows, cols, parse) {
    const glyphs = {};
    for (const k in table) {
      const bits = parse(table[k]);
      let l = cols, r = -1;
      bits.forEach((v) => { for (let c = 0; c < cols; c++) if (v & (1 << (cols - 1 - c))) { l = Math.min(l, c); r = Math.max(r, c); } });
      glyphs[k] = { rows: bits, l: r < 0 ? 0 : l, w: r < 0 ? Math.ceil(cols / 2) : r - l + 1, cols };
    }
    return { h: rows, glyphs, space: Math.ceil(cols * 0.6) };
  }
  const FONTS = {
    standard: buildFont(STANDARD, 7, 5, (s) => { const h = s.replace(/\s/g, ""); const out = []; for (let i = 0; i < 7; i++) out.push(parseInt(h.substr(i * 2, 2), 16) || 0); return out; }),
    small: buildFont(SMALL, 5, 3, (a) => a),
  };
  PX.FONTS = [
    { id: "standard", name: "Standard 5×7" },
    { id: "small", name: "Small 3×5" },
    { id: "bold", name: "Bold 5×7" },
    { id: "wide", name: "Wide 5×7" },
  ];
  function fontOf(id) { return id === "small" ? FONTS.small : FONTS.standard; }
  /** True when the pixel font draws ch itself (other characters fall back to "?"). */
  PX.hasChar = (ch, font) => ch === " " || !!(fontOf(font).glyphs[ch] || fontOf(font).glyphs[String(ch).toUpperCase()]);
  function glyphOf(font, ch) {
    if (ch === " ") return null;
    return font.glyphs[ch] || font.glyphs[ch.toUpperCase()] || font.glyphs["?"];
  }

  /** opts: {font, scale, spacing}. Returns {w, h} in pixels. */
  PX.measureText = function (text, opts) {
    const font = fontOf(opts.font), s = opts.scale || 1, extra = opts.font === "bold" ? 1 : 0, wide = opts.font === "wide" ? 2 : 1;
    const sp = opts.spacing == null ? 1 : opts.spacing;
    let w = 0, n = 0;
    for (const ch of text) { const g = glyphOf(font, ch); w += (g ? g.w * wide + extra : font.space) * s + sp * s; n++; }
    return { w: Math.max(0, n ? w - sp * s : 0), h: font.h * s };
  };

  /** Draws text into buf with a fill (solid/gradient) measured over the text box. Returns the end x. */
  PX.drawText = function (buf, text, x, y, opts) {
    const font = fontOf(opts.font), s = opts.scale || 1, bold = opts.font === "bold", wide = opts.font === "wide" ? 2 : 1;
    const sp = opts.spacing == null ? 1 : opts.spacing;
    const box = PX.measureText(text, opts);
    let cx = x;
    for (const ch of text) {
      const g = glyphOf(font, ch);
      if (!g) { cx += (font.space + sp) * s; continue; }
      for (let r = 0; r < font.h; r++) for (let c = 0; c < g.cols; c++) {
        if (!(g.rows[r] & (1 << (g.cols - 1 - c)))) continue;
        for (let k = 0; k <= (bold ? 1 : 0); k++) for (let wx = 0; wx < wide; wx++) {
          const px0 = cx + ((c - g.l) * wide + wx + k) * s, py0 = y + r * s;
          for (let a = 0; a < s; a++) for (let b = 0; b < s; b++) {
            const px = px0 + a, py = py0 + b;
            buf.set(px, py, PX.fillAt(opts.fill, px - x, py - y, box.w, box.h));
          }
        }
      }
      cx += (g.w * wide + (bold ? 1 : 0) + sp) * s;
    }
    return cx - sp * s;
  };

  /* ---------------- Icon library ---------------- */
  // Original pixel art. Letters are colour regions; shading and the outline are added automatically.
  //  1 = the icon's main colour (changeable), y gold, g metal, b wood, r red, w white, k dark, e green, u blue, p purple
  const REGION = { y: "#f5c542", g: "#c3c9d2", b: "#8a5a2b", r: "#e5483a", w: "#ffffff", k: "#2b2d33", e: "#4cc46a", u: "#4a8fe8", p: "#a65be0" };
  const FLAT = { w: true, k: true };
  const I = (cat, name, primary, rows) => ({ cat, name, primary, rows });
  PX.ICONS = {
    sword: I("Weapons", "Sword", "#c3c9d2", [".....gg", "....ggg", "...ggg.", "y.ggg..", ".yyg...", ".byy...", "b..y..."]),
    dagger: I("Weapons", "Dagger", "#c3c9d2", ["...g...", "..ggg..", "..ggg..", "..ggg..", ".yyyyy.", "...b...", "...y..."]),
    hammer: I("Weapons", "Hammer", "#c3c9d2", ["ggggg", "ggggg", "..b..", "..b..", "..b..", "..b.."]),
    axe: I("Weapons", "Axe", "#c3c9d2", ["..gg..", ".gggb.", "gggb..", ".gb...", ".b....", "b....."]),
    wand: I("Magic", "Wand", "#f5c542", [".....1", "....1w", "...b..", "..b...", ".b....", "b....."]),
    staff: I("Magic", "Orb staff", "#a65be0", ["..11.", ".1w11", ".1111", "..11.", "..b..", "..b..", "..b.."]),
    shield: I("Armour", "Shield", "#3d7be0", ["1111111", "111y111", "1yyyyy1", ".11y11.", ".11y11.", "..111..", "...1..."]),
    helmet: I("Armour", "Helmet", "#c3c9d2", [".11111.", "1111111", "1kk1kk1", "1111111", "11...11", "1.....1"]),
    chestplate: I("Armour", "Chestplate", "#c3c9d2", ["11...11", "111.111", "1111111", ".11111.", ".11111.", ".11111."]),
    boots: I("Armour", "Boots", "#8a5a2b", ["11...11", "11...11", "11...11", "1111.1111", "1111.1111"]),
    gem: I("Gems", "Gem", "#35d0e0", [".1w111.", "1111111", ".11111.", "..111..", "...1..."]),
    crystal: I("Gems", "Crystal", "#b07cff", ["..1..", ".111.", ".1w1.", ".111.", ".111.", ".111.", "..1.."]),
    emerald: I("Gems", "Emerald", "#4cc46a", ["..111..", ".1w111.", "1111111", "1111111", ".11111.", "..111.."]),
    diamond: I("Gems", "Diamond", "#35d0e0", ["..1..", ".1w1.", "11111", ".111.", "..1.."]),
    ruby: I("Gems", "Ruby", "#e5483a", [".111.", "1w111", "11111", "11111", ".111."]),
    crown: I("Royal", "Crown", "#f5c542", ["1..1..1", "11.1.11", "1111111", "1r1u1r1", "1111111"]),
    tiara: I("Royal", "Tiara", "#f5c542", ["...w...", "..1u1..", ".11111.", "11.1.11"]),
    trophy: I("Royal", "Trophy", "#f5c542", ["1111111", "1111111", ".11111.", "..111..", "...1...", ".11111."]),
    coin: I("Royal", "Coin", "#f5c542", ["..11..", ".1111.", "11w111", "111111", ".1111.", "..11.."]),
    coins: I("Royal", "Coin stack", "#f5c542", [".11111.", "1111111", ".11111.", "1111111", ".11111."]),
    potion: I("Potions", "Potion", "#e5483a", ["..bb..", "..gg..", ".g11g.", "g1w11g", "g1111g", ".gggg."]),
    potion_blue: I("Potions", "Mana potion", "#3d7be0", ["..bb..", "..gg..", ".g11g.", "g1w11g", "g1111g", ".gggg."]),
    flask: I("Potions", "Flask", "#4cc46a", ["..gg..", "..gg..", "..gg..", ".g11g.", "g1w11g", "g1111g", ".gggg."]),
    heart: I("Symbols", "Heart", "#e5483a", [".11.11.", "1w11111", "1111111", ".11111.", "..111..", "...1..."]),
    star: I("Magic", "Star", "#f5c542", ["...1...", "..111..", "1111111", ".11111.", ".11.11.", "1.....1"]),
    sparkle: I("Magic", "Sparkle", "#ffffff", ["...1...", "...1...", "..111..", "1111111", "..111..", "...1...", "...1..."]),
    moon: I("Magic", "Moon", "#f2e7a0", ["..111..", ".11....", "11.....", "11.....", "11.....", ".11....", "..111.."]),
    sun: I("Magic", "Sun", "#f5c542", [".1.1.1.", "..111..", "1111111", "..111..", ".1.1.1."]),
    flame: I("Magic", "Flame", "#e5483a", ["...1...", "..11...", "..11y..", ".11yy1.", ".1yyy1.", "11yyy11", ".11111."]),
    snowflake: I("Magic", "Snowflake", "#bfe6ff", ["...1...", ".1.1.1.", "..111..", "1111111", "..111..", ".1.1.1.", "...1..."]),
    lightning: I("Magic", "Lightning", "#f5c542", ["...11", "..11.", ".1111", "..11.", ".11..", "11..."]),
    rune: I("Magic", "Rune circle", "#a65be0", ["..111..", ".1...1.", "1..1..1", "1.111.1", "1..1..1", ".1...1.", "..111.."]),
    skull: I("Symbols", "Skull", "#ffffff", [".wwwww.", "wwwwwww", "wkwwwkw", "wwwwwww", ".wkwkw.", ".wwwww."]),
    key: I("Symbols", "Key", "#f5c542", [".11....", "1.1....", ".111111", "....1.1"]),
    lock: I("Symbols", "Lock", "#f5c542", [".ggg.", "g...g", "11111", "11k11", "11111"]),
    book: I("Symbols", "Book", "#a0412d", ["b11111.", "b11111w", "b1yy11w", "b11111w", "b11111w", "bwwwwww"]),
    scroll: I("Symbols", "Scroll", "#f0e2b6", [".11111.", "b1kkk1b", ".11111.", ".1kkk1.", ".11111.", "b11111b"]),
    flag: I("Symbols", "Flag", "#e5483a", ["b1111", "b111.", "b1111", "b....", "b...."]),
    wing: I("Symbols", "Wing", "#ffffff", ["1......", "11.....", "111.1..", "1111.11", "1111111", ".11111."]),
    check: I("Symbols", "Check", "#4cc46a", ["......1", ".....11", "1...11.", "11.11..", ".111...", "..1...."]),
    cross: I("Symbols", "Cross", "#e5483a", ["1.....1", ".1...1.", "..1.1..", "...1...", "..1.1..", ".1...1.", "1.....1"]),
    arrow: I("Symbols", "Arrow up", "#4cc46a", ["...1...", "..111..", ".11111.", "1111111", "..111..", "..111.."]),
    leaf: I("Nature", "Leaf", "#4cc46a", ["...111", ".11111", ".1111.", ".111..", "1....."]),
    flower: I("Nature", "Flower", "#e5483a", [".1.1.", "11y11", ".1.1.", "..e..", "..e.."]),
    clover: I("Nature", "Clover", "#4cc46a", [".11.11.", "1111111", ".11111.", "1111111", ".11.11.", "...b..."]),
    dot: I("Decor", "Dot", "#ffffff", [".11.", "1111", "1111", ".11."]),
    diamond_deco: I("Decor", "Diamond", "#ffffff", ["..1..", ".111.", "11111", ".111.", "..1.."]),
    chevron: I("Decor", "Chevron", "#ffffff", ["1....", "11...", "111..", "11...", "1...."]),
    chevron_l: I("Decor", "Chevron left", "#ffffff", ["....1", "...11", "..111", "...11", "....1"]),
    bar: I("Decor", "Bar", "#ffffff", ["1", "1", "1", "1", "1", "1", "1"]),
    square: I("Decor", "Square", "#e5483a", ["1111111", "1111111", "1111111", "1111111", "1111111", "1111111", "1111111"]),
  };
  PX.ICON_CATEGORIES = ["Weapons", "Armour", "Gems", "Royal", "Potions", "Magic", "Nature", "Symbols", "Decor"];

  /** Renders a library icon. opts: {color, outline (bool), outlineColor, shade (bool)}. */
  PX.iconBuffer = function (key, opts) {
    const icon = PX.ICONS[key] || PX.ICONS.square;
    opts = opts || {};
    const rows = icon.rows, h = rows.length, w = Math.max(...rows.map((r) => r.length));
    const pad = opts.outline === false ? 0 : 1;
    const buf = new Buffer(w + pad * 2, h + pad * 2);
    const filled = (x, y) => y >= 0 && y < h && x >= 0 && x < (rows[y] || "").length && rows[y][x] !== ".";
    const main = PX.rgba(opts.color || icon.primary);
    for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
      const ch = (rows[y] || "")[x];
      if (!ch || ch === ".") continue;
      let c = ch === "1" ? main : PX.rgba(REGION[ch] || "#ff00ff");
      if (opts.shade !== false && !FLAT[ch]) {
        if (!filled(x, y - 1) || !filled(x - 1, y)) c = PX.lighten(c, 0.3);
        else if (!filled(x, y + 1) || !filled(x + 1, y)) c = PX.darken(c, 0.28);
      }
      buf.set(x + pad, y + pad, c);
    }
    return pad ? PX.outline(buf, PX.rgba(opts.outlineColor || "#1b1b1f"), false) : buf;
  };

  /* ---------------- Effects ---------------- */
  /** Adds a 1px outline around everything drawn (the buffer must have room around it). */
  PX.outline = function (buf, color, diagonal) {
    const out = new Buffer(buf.w, buf.h);
    for (let y = 0; y < buf.h; y++) for (let x = 0; x < buf.w; x++) {
      if (buf.alpha(x, y)) continue;
      let near = buf.alpha(x - 1, y) || buf.alpha(x + 1, y) || buf.alpha(x, y - 1) || buf.alpha(x, y + 1);
      if (!near && diagonal) near = buf.alpha(x - 1, y - 1) || buf.alpha(x + 1, y - 1) || buf.alpha(x - 1, y + 1) || buf.alpha(x + 1, y + 1);
      if (near) out.set(x, y, color);
    }
    out.draw(buf, 0, 0);
    return out;
  };
  /** A solid-colour copy offset by (dx, dy) behind the pixels. */
  PX.shadow = function (buf, color, dx, dy) {
    const out = new Buffer(buf.w, buf.h);
    for (let y = 0; y < buf.h; y++) for (let x = 0; x < buf.w; x++) if (buf.alpha(x, y)) out.blend(x + dx, y + dy, [color[0], color[1], color[2], Math.round(color[3] * buf.alpha(x, y) / 255)]);
    out.draw(buf, 0, 0);
    return out;
  };
  /** Lightens the top edge of every shape. */
  PX.highlight = function (buf, color, strength) {
    const out = buf.clone();
    for (let y = 0; y < buf.h; y++) for (let x = 0; x < buf.w; x++) if (buf.alpha(x, y) && !buf.alpha(x, y - 1)) out.blend(x, y, [color[0], color[1], color[2], Math.round(255 * (strength == null ? 0.55 : strength))]);
    return out;
  };

  /* ---------------- Drawing helpers for tools ---------------- */
  PX.line = function (x0, y0, x1, y1, plot) {
    let dx = Math.abs(x1 - x0), sx = x0 < x1 ? 1 : -1, dy = -Math.abs(y1 - y0), sy = y0 < y1 ? 1 : -1, err = dx + dy;
    for (;;) { plot(x0, y0); if (x0 === x1 && y0 === y1) break; const e2 = 2 * err; if (e2 >= dy) { err += dy; x0 += sx; } if (e2 <= dx) { err += dx; y0 += sy; } }
  };
  PX.rectPoints = function (x0, y0, x1, y1, filled, plot) {
    const ax = Math.min(x0, x1), bx = Math.max(x0, x1), ay = Math.min(y0, y1), by = Math.max(y0, y1);
    for (let y = ay; y <= by; y++) for (let x = ax; x <= bx; x++) if (filled || x === ax || x === bx || y === ay || y === by) plot(x, y);
  };
  PX.ellipsePoints = function (x0, y0, x1, y1, filled, plot) {
    const ax = Math.min(x0, x1), bx = Math.max(x0, x1), ay = Math.min(y0, y1), by = Math.max(y0, y1);
    const cx = (ax + bx) / 2, cy = (ay + by) / 2, rx = (bx - ax) / 2 + 0.5, ry = (by - ay) / 2 + 0.5;
    const inside = (x, y) => ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1;
    for (let y = ay; y <= by; y++) for (let x = ax; x <= bx; x++) {
      if (!inside(x, y)) continue;
      if (filled || !inside(x - 1, y) || !inside(x + 1, y) || !inside(x, y - 1) || !inside(x, y + 1)) plot(x, y);
    }
  };
  PX.floodFill = function (buf, sx, sy, color, tolerance) {
    if (!buf.inside(sx, sy)) return 0;
    const target = buf.get(sx, sy), tol = tolerance || 0;
    const same = (c) => Math.abs(c[0] - target[0]) <= tol && Math.abs(c[1] - target[1]) <= tol && Math.abs(c[2] - target[2]) <= tol && Math.abs(c[3] - target[3]) <= tol;
    if (target.every((v, i) => v === color[i])) return 0;
    const seen = new Uint8Array(buf.w * buf.h), stack = [[sx, sy]];
    let n = 0;
    while (stack.length) {
      const [x, y] = stack.pop();
      if (!buf.inside(x, y) || seen[y * buf.w + x]) continue;
      seen[y * buf.w + x] = 1;
      if (!same(buf.get(x, y))) continue;
      buf.set(x, y, color); n++;
      stack.push([x + 1, y], [x - 1, y], [x, y + 1], [x, y - 1]);
    }
    return n;
  };
})();
