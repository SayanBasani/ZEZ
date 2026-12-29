/* Pure ISO/IEC 18004 Byte-Mode QR Code SVG Generator (Versions 1-10, EC Level M, zero external dependencies) */
(function (root) {
  "use strict";

  const EXP = new Uint8Array(512);
  const LOG = new Uint8Array(256);
  (function initGalois() {
    let x = 1;
    for (let i = 0; i < 255; i++) {
      EXP[i] = x;
      LOG[x] = i;
      x <<= 1;
      if (x & 0x100) x ^= 0x11d;
    }
    for (let i = 255; i < 512; i++) EXP[i] = EXP[i - 255];
  })();

  function gfMul(a, b) {
    if (a === 0 || b === 0) return 0;
    return EXP[LOG[a] + LOG[b]];
  }

  function rsGeneratorPoly(ecLen) {
    let poly = [1];
    for (let i = 0; i < ecLen; i++) {
      const next = new Array(poly.length + 1).fill(0);
      const factor = EXP[i];
      for (let j = 0; j < poly.length; j++) {
        next[j] ^= poly[j];
        next[j + 1] ^= gfMul(poly[j], factor);
      }
      poly = next;
    }
    return poly;
  }

  function rsComputeEc(data, ecLen) {
    const gen = rsGeneratorPoly(ecLen);
    const res = new Uint8Array(ecLen);
    for (let i = 0; i < data.length; i++) {
      const factor = data[i] ^ res[0];
      for (let j = 0; j < ecLen - 1; j++) {
        res[j] = res[j + 1] ^ gfMul(gen[j + 1], factor);
      }
      res[ecLen - 1] = gfMul(gen[ecLen], factor);
    }
    return res;
  }

  // [version]: { ecPerBlock, blocks: [[count, dataCodewords], ...], align: [...], remBits }
  const VERSION_M = {
    1:  { ecPerBlock: 10, blocks: [[1, 16]], align: [], remBits: 0 },
    2:  { ecPerBlock: 16, blocks: [[1, 28]], align: [6, 18], remBits: 7 },
    3:  { ecPerBlock: 26, blocks: [[1, 44]], align: [6, 22], remBits: 7 },
    4:  { ecPerBlock: 18, blocks: [[2, 32]], align: [6, 26], remBits: 7 },
    5:  { ecPerBlock: 24, blocks: [[2, 43]], align: [6, 30], remBits: 7 },
    6:  { ecPerBlock: 16, blocks: [[4, 27]], align: [6, 34], remBits: 7 },
    7:  { ecPerBlock: 18, blocks: [[4, 31]], align: [6, 22, 38], remBits: 0 },
    8:  { ecPerBlock: 22, blocks: [[2, 38], [2, 39]], align: [6, 24, 42], remBits: 0 },
    9:  { ecPerBlock: 22, blocks: [[3, 36], [2, 37]], align: [6, 26, 46], remBits: 0 },
    10: { ecPerBlock: 26, blocks: [[4, 43], [1, 44]], align: [6, 28, 50], remBits: 0 },
  };

  function encodeUtf8Bytes(str) {
    if (typeof TextEncoder !== "undefined") {
      return Array.from(new TextEncoder().encode(str));
    }
    const out = [];
    for (let i = 0; i < str.length; i++) out.push(str.charCodeAt(i) & 0xff);
    return out;
  }

  function pickVersion(byteLen) {
    for (let v = 1; v <= 10; v++) {
      const spec = VERSION_M[v];
      let totalData = 0;
      for (const [cnt, dc] of spec.blocks) totalData += cnt * dc;
      const ccBits = v >= 10 ? 16 : 8;
      const capacityBytes = Math.floor((totalData * 8 - 4 - ccBits) / 8);
      if (byteLen <= capacityBytes) return v;
    }
    throw new Error("QR payload too long for versions 1-10.");
  }

  function buildCodewords(bytes, version) {
    const spec = VERSION_M[version];
    let totalData = 0;
    for (const [cnt, dc] of spec.blocks) totalData += cnt * dc;

    const bits = [];
    function pushBits(val, len) {
      for (let i = len - 1; i >= 0; i--) bits.push((val >> i) & 1);
    }

    pushBits(0b0100, 4); // Byte mode
    pushBits(bytes.length, version >= 10 ? 16 : 8);
    for (const b of bytes) pushBits(b, 8);

    const maxBits = totalData * 8;
    const termLen = Math.min(4, maxBits - bits.length);
    pushBits(0, termLen);
    while (bits.length % 8 !== 0) bits.push(0);

    const padBytes = [0xec, 0x11];
    let padIdx = 0;
    while (bits.length < maxBits) {
      pushBits(padBytes[padIdx % 2], 8);
      padIdx++;
    }

    const dataBytes = new Uint8Array(totalData);
    for (let i = 0; i < totalData; i++) {
      let v = 0;
      for (let b = 0; b < 8; b++) v = (v << 1) | bits[i * 8 + b];
      dataBytes[i] = v;
    }

    const dataBlocks = [];
    const ecBlocks = [];
    let offset = 0;
    for (const [cnt, dc] of spec.blocks) {
      for (let c = 0; c < cnt; c++) {
        const blk = dataBytes.subarray(offset, offset + dc);
        offset += dc;
        dataBlocks.push(blk);
        ecBlocks.push(rsComputeEc(blk, spec.ecPerBlock));
      }
    }

    const maxDataLen = Math.max(...dataBlocks.map((b) => b.length));
    const interleaved = [];
    for (let i = 0; i < maxDataLen; i++) {
      for (const blk of dataBlocks) {
        if (i < blk.length) interleaved.push(blk[i]);
      }
    }
    for (let i = 0; i < spec.ecPerBlock; i++) {
      for (const ec of ecBlocks) interleaved.push(ec[i]);
    }
    return interleaved;
  }

  function makeEmptyMatrix(size) {
    return Array.from({ length: size }, () => new Int8Array(size).fill(-1));
  }

  function placeFinder(mat, isFunc, r, c) {
    for (let dr = -1; dr <= 7; dr++) {
      for (let dc = -1; dc <= 7; dc++) {
        const rr = r + dr;
        const cc = c + dc;
        if (rr < 0 || rr >= mat.length || cc < 0 || cc >= mat.length) continue;
        isFunc[rr][cc] = 1;
        if (dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6) {
          const onBorder = dr === 0 || dr === 6 || dc === 0 || dc === 6;
          const inCore = dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4;
          mat[rr][cc] = onBorder || inCore ? 1 : 0;
        } else {
          mat[rr][cc] = 0;
        }
      }
    }
  }

  function placeAlignment(mat, isFunc, r, c) {
    for (let dr = -2; dr <= 2; dr++) {
      for (let dc = -2; dc <= 2; dc++) {
        const rr = r + dr;
        const cc = c + dc;
        isFunc[rr][cc] = 1;
        const dist = Math.max(Math.abs(dr), Math.abs(dc));
        mat[rr][cc] = dist === 0 || dist === 2 ? 1 : 0;
      }
    }
  }

  function getFormatBits(maskIdx) {
    const data = (0b00 << 3) | (maskIdx & 7); // EC level M = 00
    let rem = data << 10;
    for (let i = 4; i >= 0; i--) {
      if ((rem >> (i + 10)) & 1) rem ^= 0x537 << i;
    }
    return ((data << 10) | rem) ^ 0x5412;
  }

  function getVersionBits(version) {
    let rem = version << 12;
    for (let i = 5; i >= 0; i--) {
      if ((rem >> (i + 12)) & 1) rem ^= 0x1f25 << i;
    }
    return (version << 12) | rem;
  }

  function drawFunctionPatterns(mat, isFunc, version) {
    const size = mat.length;
    placeFinder(mat, isFunc, 0, 0);
    placeFinder(mat, isFunc, 0, size - 7);
    placeFinder(mat, isFunc, size - 7, 0);

    const centers = VERSION_M[version].align;
    for (const r of centers) {
      for (const c of centers) {
        if (isFunc[r][c]) continue;
        placeAlignment(mat, isFunc, r, c);
      }
    }

    for (let i = 8; i < size - 8; i++) {
      isFunc[6][i] = 1;
      mat[6][i] = i % 2 === 0 ? 1 : 0;
      isFunc[i][6] = 1;
      mat[i][6] = i % 2 === 0 ? 1 : 0;
    }

    // Dark module
    isFunc[size - 8][8] = 1;
    mat[size - 8][8] = 1;

    // Reserve format strips
    for (let i = 0; i < 9; i++) {
      if (i !== 6) {
        isFunc[8][i] = 1;
        isFunc[i][8] = 1;
      }
    }
    for (let i = size - 8; i < size; i++) {
      isFunc[8][i] = 1;
    }
    for (let i = size - 7; i < size; i++) {
      isFunc[i][8] = 1;
    }

    if (version >= 7) {
      const vBits = getVersionBits(version);
      for (let i = 0; i < 18; i++) {
        const bit = (vBits >> i) & 1;
        const a = Math.floor(i / 3);
        const b = size - 11 + (i % 3);
        isFunc[a][b] = 1;
        mat[a][b] = bit;
        isFunc[b][a] = 1;
        mat[b][a] = bit;
      }
    }
  }

  function applyFormat(mat, maskIdx) {
    const size = mat.length;
    const fmt = getFormatBits(maskIdx);
    for (let i = 0; i < 15; i++) {
      const bit = (fmt >> i) & 1;
      if (i < 6) mat[i][8] = bit;
      else if (i < 8) mat[i + 1][8] = bit;
      else mat[size - 15 + i][8] = bit;

      if (i < 8) mat[8][size - 1 - i] = bit;
      else if (i < 9) mat[8][15 - i] = bit;
      else mat[8][14 - i] = bit;
    }
  }

  function placeDataBits(mat, isFunc, codewords) {
    const size = mat.length;
    const totalBits = codewords.length * 8;
    let bitIdx = 0;
    let upward = true;

    for (let col = size - 1; col >= 1; col -= 2) {
      if (col === 6) col--;
      for (let step = 0; step < size; step++) {
        const row = upward ? size - 1 - step : step;
        for (let dc = 0; dc < 2; dc++) {
          const cc = col - dc;
          if (isFunc[row][cc]) continue;
          let bit = 0;
          if (bitIdx < totalBits) {
            bit = (codewords[bitIdx >> 3] >> (7 - (bitIdx & 7))) & 1;
            bitIdx++;
          }
          mat[row][cc] = bit;
        }
      }
      upward = !upward;
    }
  }

  function maskBit(maskIdx, r, c) {
    switch (maskIdx) {
      case 0: return ((r + c) & 1) === 0;
      case 1: return (r & 1) === 0;
      case 2: return c % 3 === 0;
      case 3: return (r + c) % 3 === 0;
      case 4: return ((Math.floor(r / 2) + Math.floor(c / 3)) & 1) === 0;
      case 5: return ((r * c) % 2 + (r * c) % 3) === 0;
      case 6: return (((r * c) % 2 + (r * c) % 3) & 1) === 0;
      case 7: return (((r + c) % 2 + (r * c) % 3) & 1) === 0;
      default: return false;
    }
  }

  function scoreMatrix(mat) {
    const n = mat.length;
    let penalty = 0;

    // Rule 1: 5+ adjacent same-color modules in row/col
    for (let r = 0; r < n; r++) {
      let runColor = mat[r][0], runLen = 1;
      for (let c = 1; c < n; c++) {
        if (mat[r][c] === runColor) {
          runLen++;
        } else {
          if (runLen >= 5) penalty += 3 + (runLen - 5);
          runColor = mat[r][c];
          runLen = 1;
        }
      }
      if (runLen >= 5) penalty += 3 + (runLen - 5);
    }
    for (let c = 0; c < n; c++) {
      let runColor = mat[0][c], runLen = 1;
      for (let r = 1; r < n; r++) {
        if (mat[r][c] === runColor) {
          runLen++;
        } else {
          if (runLen >= 5) penalty += 3 + (runLen - 5);
          runColor = mat[r][c];
          runLen = 1;
        }
      }
      if (runLen >= 5) penalty += 3 + (runLen - 5);
    }

    // Rule 2: 2x2 blocks
    for (let r = 0; r < n - 1; r++) {
      for (let c = 0; c < n - 1; c++) {
        const v = mat[r][c];
        if (v === mat[r][c + 1] && v === mat[r + 1][c] && v === mat[r + 1][c + 1]) penalty += 3;
      }
    }

    // Rule 3: finder-like patterns in rows/cols
    const p1 = [1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0];
    const p2 = [0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1];
    for (let r = 0; r < n; r++) {
      for (let c = 0; c <= n - 11; c++) {
        let m1 = true, m2 = true;
        for (let k = 0; k < 11; k++) {
          if (mat[r][c + k] !== p1[k]) m1 = false;
          if (mat[r][c + k] !== p2[k]) m2 = false;
        }
        if (m1 || m2) penalty += 40;
      }
    }
    for (let c = 0; c < n; c++) {
      for (let r = 0; r <= n - 11; r++) {
        let m1 = true, m2 = true;
        for (let k = 0; k < 11; k++) {
          if (mat[r + k][c] !== p1[k]) m1 = false;
          if (mat[r + k][c] !== p2[k]) m2 = false;
        }
        if (m1 || m2) penalty += 40;
      }
    }

    // Rule 4: dark ratio
    let dark = 0;
    for (let r = 0; r < n; r++) {
      for (let c = 0; c < n; c++) if (mat[r][c] === 1) dark++;
    }
    const pct = (dark * 100) / (n * n);
    penalty += Math.floor(Math.abs(pct - 50) / 5) * 10;
    return penalty;
  }

  function encodeMatrix(text) {
    const bytes = encodeUtf8Bytes(String(text || ""));
    const version = pickVersion(bytes.length);
    const size = version * 4 + 17;
    const codewords = buildCodewords(bytes, version);

    const baseMat = makeEmptyMatrix(size);
    const isFunc = makeEmptyMatrix(size).map((row) => row.fill(0));
    drawFunctionPatterns(baseMat, isFunc, version);
    placeDataBits(baseMat, isFunc, codewords);

    let bestMask = 0;
    let bestScore = Infinity;
    let bestMat = null;

    for (let mask = 0; mask < 8; mask++) {
      const candidate = baseMat.map((row) => new Int8Array(row));
      for (let r = 0; r < size; r++) {
        for (let c = 0; c < size; c++) {
          if (!isFunc[r][c] && maskBit(mask, r, c)) {
            candidate[r][c] ^= 1;
          }
        }
      }
      applyFormat(candidate, mask);
      const score = scoreMatrix(candidate);
      if (score < bestScore) {
        bestScore = score;
        bestMask = mask;
        bestMat = candidate;
      }
    }

    return { version, size, mask: bestMask, matrix: bestMat };
  }

  function toSvg(text, opts) {
    const { size, matrix } = encodeMatrix(text);
    const quiet = (opts && typeof opts.quiet === "number") ? opts.quiet : 3;
    const total = size + quiet * 2;
    const fg = (opts && opts.fg) || "#0f172a";
    const bg = (opts && opts.bg) || "#ffffff";
    let d = "";
    for (let r = 0; r < size; r++) {
      for (let c = 0; c < size; c++) {
        if (matrix[r][c] === 1) {
          d += `M${c + quiet},${r + quiet}h1v1h-1z`;
        }
      }
    }
    return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${total} ${total}" shape-rendering="crispEdges" role="img" aria-label="Quacky Web Login QR Code"><rect width="${total}" height="${total}" fill="${bg}"/><path d="${d}" fill="${fg}"/></svg>`;
  }

  const api = { encodeMatrix, toSvg };
  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  } else {
    root.QuackyQR = api;
  }
})(typeof globalThis !== "undefined" ? globalThis : this);
