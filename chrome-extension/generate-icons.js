const fs = require("fs");
const zlib = require("zlib");
const path = require("path");

const dir = path.join(__dirname, "icons");
fs.mkdirSync(dir, { recursive: true });

function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    c ^= buf[i];
    for (let k = 0; k < 8; k++) c = (c >>> 1) ^ (0xedb88320 & -(c & 1));
  }
  return (c ^ 0xffffffff) >>> 0;
}

function chunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const t = Buffer.from(type);
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(Buffer.concat([t, data])), 0);
  return Buffer.concat([len, t, data, crc]);
}

function makeIcon(size) {
  const raw = Buffer.alloc((size * 4 + 1) * size);
  for (let y = 0; y < size; y++) {
    const row = y * (size * 4 + 1);
    raw[row] = 0;
    for (let x = 0; x < size; x++) {
      const idx = row + 1 + x * 4;
      const nx = (x + 0.5) / size;
      const ny = (y + 0.5) / size;
      let r = 11, g = 18, b = 32, a = 255;
      const inOuter = nx > 0.1 && nx < 0.9 && ny > 0.18 && ny < 0.78;
      const inInner = nx > 0.18 && nx < 0.82 && ny > 0.26 && ny < 0.70;
      const inStand = nx > 0.35 && nx < 0.65 && ny >= 0.81 && ny < 0.87;
      if (inOuter || inStand) { r = 16; g = 185; b = 129; }
      if (inInner) { r = 11; g = 18; b = 32; }
      if (nx >= 0.42 && nx <= 0.64) {
        const t = (nx - 0.42) / 0.22;
        const halfH = 0.14 * (1 - t);
        if (Math.abs(ny - 0.48) <= halfH) { r = 248; g = 250; b = 252; }
      }
      raw[idx] = r; raw[idx + 1] = g; raw[idx + 2] = b; raw[idx + 3] = a;
    }
  }
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(size, 0);
  ihdr.writeUInt32BE(size, 4);
  ihdr[8] = 8; ihdr[9] = 6; ihdr[10] = 0; ihdr[11] = 0; ihdr[12] = 0;
  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  return Buffer.concat([sig, chunk("IHDR", ihdr), chunk("IDAT", zlib.deflateSync(raw)), chunk("IEND", Buffer.alloc(0))]);
}

for (const s of [16, 48, 128]) {
  fs.writeFileSync(path.join(dir, `icon${s}.png`), makeIcon(s));
}
console.log("Icons generated in:", dir);
