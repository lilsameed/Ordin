// Zero-dependency pure-JS CSV and XLSX reader + XLSX template writer.
// Works identically in modern browsers and Node.js 18+ (uses standard DecompressionStream).

import { excelSerialToDate, excelFractionToTime } from "./normalizer.js";
export { excelSerialToDate, excelFractionToTime };

const TEXT_ENCODER = new TextEncoder();
const TEXT_DECODER = new TextDecoder("utf-8");

// --- CRC32 for ZIP creation ---
const CRC_TABLE = new Uint32Array(256);
for (let i = 0; i < 256; i++) {
  let c = i;
  for (let j = 0; j < 8; j++) {
    c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  }
  CRC_TABLE[i] = c >>> 0;
}

function crc32(bytes) {
  let c = 0xffffffff;
  for (let i = 0; i < bytes.length; i++) {
    c = CRC_TABLE[(c ^ bytes[i]) & 0xff] ^ (c >>> 8);
  }
  return (c ^ 0xffffffff) >>> 0;
}

// --- Minimal ZIP Writer (STORE method 0: universal compatibility with Excel, Sheets, openpyxl, Claude) ---
function createZip(files) {
  const localParts = [];
  const centralParts = [];
  let offset = 0;

  for (const file of files) {
    const nameBytes = TEXT_ENCODER.encode(file.name);
    const dataBytes = file.data instanceof Uint8Array ? file.data : TEXT_ENCODER.encode(String(file.data));
    const crc = crc32(dataBytes);
    const size = dataBytes.length;

    const localHeader = new Uint8Array(30 + nameBytes.length);
    const ldv = new DataView(localHeader.buffer);
    ldv.setUint32(0, 0x04034b50, true); // Local file header signature
    ldv.setUint16(4, 20, true);         // Version needed
    ldv.setUint16(6, 0x0800, true);     // UTF-8 flag
    ldv.setUint16(8, 0, true);          // Method 0 = STORE
    ldv.setUint16(10, 0, true);         // Mod time
    ldv.setUint16(12, 0x5421, true);    // Mod date
    ldv.setUint32(14, crc, true);
    ldv.setUint32(18, size, true);
    ldv.setUint32(22, size, true);
    ldv.setUint16(26, nameBytes.length, true);
    ldv.setUint16(28, 0, true);
    localHeader.set(nameBytes, 30);

    localParts.push(localHeader, dataBytes);

    const centralHeader = new Uint8Array(46 + nameBytes.length);
    const cdv = new DataView(centralHeader.buffer);
    cdv.setUint32(0, 0x02014b50, true); // Central directory signature
    cdv.setUint16(4, 20, true);         // Version made by
    cdv.setUint16(6, 20, true);         // Version needed
    cdv.setUint16(8, 0x0800, true);     // UTF-8 flag
    cdv.setUint16(10, 0, true);         // Method 0 = STORE
    cdv.setUint16(12, 0, true);
    cdv.setUint16(14, 0x5421, true);
    cdv.setUint32(16, crc, true);
    cdv.setUint32(20, size, true);
    cdv.setUint32(24, size, true);
    cdv.setUint16(28, nameBytes.length, true);
    cdv.setUint16(30, 0, true);
    cdv.setUint16(32, 0, true);
    cdv.setUint16(34, 0, true);
    cdv.setUint16(36, 0, true);
    cdv.setUint32(38, 0, true);
    cdv.setUint32(42, offset, true);
    centralHeader.set(nameBytes, 46);

    centralParts.push(centralHeader);
    offset += localHeader.length + dataBytes.length;
  }

  const centralSize = centralParts.reduce((s, p) => s + p.length, 0);
  const eocd = new Uint8Array(22);
  const edv = new DataView(eocd.buffer);
  edv.setUint32(0, 0x06054b50, true);
  edv.setUint16(4, 0, true);
  edv.setUint16(6, 0, true);
  edv.setUint16(8, files.length, true);
  edv.setUint16(10, files.length, true);
  edv.setUint32(12, centralSize, true);
  edv.setUint32(16, offset, true);
  edv.setUint16(20, 0, true);

  const totalSize = offset + centralSize + eocd.length;
  const out = new Uint8Array(totalSize);
  let pos = 0;
  for (const part of [...localParts, ...centralParts, eocd]) {
    out.set(part, pos);
    pos += part.length;
  }
  return out;
}

// --- XML helpers ---
function escapeXml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&apos;");
}

function unescapeXml(str) {
  return String(str ?? "")
    .replace(/&#x([0-9a-fA-F]+);/g, (_, hex) => String.fromCodePoint(parseInt(hex, 16)))
    .replace(/&#(\d+);/g, (_, dec) => String.fromCodePoint(parseInt(dec, 10)))
    .replace(/&quot;/g, "\"")
    .replace(/&apos;/g, "'")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&amp;/g, "&");
}

function colIndexToLetter(index) {
  let n = index + 1;
  let out = "";
  while (n > 0) {
    const r = (n - 1) % 26;
    out = String.fromCharCode(65 + r) + out;
    n = Math.floor((n - 1) / 26);
  }
  return out;
}

function colLetterToIndex(letters) {
  let index = 0;
  for (let i = 0; i < letters.length; i++) {
    const ch = letters.charCodeAt(i);
    if (ch >= 65 && ch <= 90) {
      index = index * 26 + (ch - 64);
    } else if (ch >= 97 && ch <= 122) {
      index = index * 26 + (ch - 96);
    }
  }
  return Math.max(0, index - 1);
}

// --- XLSX Template Builder ---
export function buildXlsxBytes(sheetName, headers, rows = []) {
  const safeSheetName = String(sheetName || "Sheet1").replace(/[:\\/?*\[\]]/g, " ").slice(0, 31);
  const allRows = [headers, ...rows];

  const colWidthsXml = headers
    .map((h, i) => {
      const lower = String(h).toLowerCase();
      let width = 16;
      if (lower.includes("faculty") || lower.includes("department") || lower.includes("title")) width = 30;
      else if (lower.includes("note") || lower.includes("teacher")) width = 24;
      else if (lower.includes("semester") || lower.includes("section") || lower.includes("start") || lower.includes("end") || lower.includes("starred")) width = 11;
      else if (lower.includes("code") || lower.includes("date")) width = 14;
      return `<col min="${i + 1}" max="${i + 1}" width="${width}" customWidth="1"/>`;
    })
    .join("");

  const sheetRowsXml = allRows
    .map((row, rIdx) => {
      const rowNum = rIdx + 1;
      const cellsXml = headers
        .map((_, cIdx) => {
          const val = row[cIdx] ?? "";
          const ref = `${colIndexToLetter(cIdx)}${rowNum}`;
          const styleIdx = rIdx === 0 ? "1" : "2"; // 1 = bold header, 2 = text format (@)
          return `<c r="${ref}" t="inlineStr" s="${styleIdx}"><is><t xml:space="preserve">${escapeXml(val)}</t></is></c>`;
        })
        .join("");
      return `<row r="${rowNum}"${rIdx === 0 ? " ht=\"22\" customHeight=\"1\"" : ""}>${cellsXml}</row>`;
    })
    .join("");

  // Add 1 blank formatted template row with text format (@) so users typing HH:MM or YYYY-MM-DD keep text
  const extraBlankRows = [];
  if (rows.length === 0) {
    for (let r = 2; r <= 20; r++) {
      const blankCells = headers
        .map((_, cIdx) => `<c r="${colIndexToLetter(cIdx)}${r}" s="2"/>`)
        .join("");
      extraBlankRows.push(`<row r="${r}">${blankCells}</row>`);
    }
  }

  const contentTypesXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>`;

  const rootRelsXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>`;

  const workbookXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="${escapeXml(safeSheetName)}" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>`;

  const workbookRelsXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>`;

  // style 0: default, style 1: bold header w/ subtle gray fill, style 2: plain text (@)
  const stylesXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
  </fonts>
  <fills count="3">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF18181B"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FFD4D4D8"/></left>
      <right style="thin"><color rgb="FFD4D4D8"/></right>
      <top style="thin"><color rgb="FFD4D4D8"/></top>
      <bottom style="thin"><color rgb="FFD4D4D8"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="3">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="49" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyNumberFormat="1" applyAlignment="1"><alignment vertical="center"/></xf>
    <xf numFmtId="49" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
  </cellXfs>
</styleSheet>`;

  const sheetXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>
  <cols>${colWidthsXml}</cols>
  <sheetData>${sheetRowsXml}${extraBlankRows.join("")}</sheetData>
</worksheet>`;

  return createZip([
    { name: "[Content_Types].xml", data: contentTypesXml },
    { name: "_rels/.rels", data: rootRelsXml },
    { name: "xl/workbook.xml", data: workbookXml },
    { name: "xl/_rels/workbook.xml.rels", data: workbookRelsXml },
    { name: "xl/styles.xml", data: stylesXml },
    { name: "xl/worksheets/sheet1.xml", data: sheetXml }
  ]);
}

// --- RFC 4180 CSV Parser ---
export function parseCsvText(rawText) {
  const text = String(rawText ?? "").replace(/^\uFEFF/, "");
  const rows = [];
  let row = [];
  let field = "";
  let inQuotes = false;

  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (inQuotes) {
      if (ch === "\"") {
        if (text[i + 1] === "\"") {
          field += "\"";
          i++;
        } else {
          inQuotes = false;
        }
      } else {
        field += ch;
      }
    } else if (ch === "\"") {
      inQuotes = true;
    } else if (ch === ",") {
      row.push(field);
      field = "";
    } else if (ch === "\r" || ch === "\n") {
      if (ch === "\r" && text[i + 1] === "\n") i++;
      row.push(field);
      rows.push(row);
      row = [];
      field = "";
    } else {
      field += ch;
    }
  }
  if (field.length > 0 || row.length > 0) {
    row.push(field);
    rows.push(row);
  }
  // Drop trailing completely empty rows
  while (rows.length > 0 && rows[rows.length - 1].every((c) => String(c ?? "").trim() === "")) {
    rows.pop();
  }
  return rows;
}

// --- Minimal ZIP Reader (handles STORE method 0 and DEFLATE method 8 via DecompressionStream) ---
async function inflateRawBytes(compressed) {
  if (typeof DecompressionStream !== "function") {
    throw new Error("Your browser does not support reading compressed .xlsx files. Please save as .csv and upload.");
  }
  const stream = new Blob([compressed]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
  const response = new Response(stream);
  return new Uint8Array(await response.arrayBuffer());
}

const MAX_ZIP_ENTRIES = 500;
const MAX_INFLATED_BYTES = 25 * 1024 * 1024;
const MAX_SPREADSHEET_ROWS = 5000;

async function readZipEntries(arrayBuffer) {
  const bytes = arrayBuffer instanceof Uint8Array ? arrayBuffer : new Uint8Array(arrayBuffer);
  if (bytes.length > 12 * 1024 * 1024) {
    throw new Error("File is too large to process safely (max 10 MB).");
  }
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);

  // Locate End of Central Directory (search backwards up to 65KB)
  let eocdOffset = -1;
  const minOffset = Math.max(0, bytes.length - 65557);
  for (let i = bytes.length - 22; i >= minOffset; i--) {
    if (view.getUint32(i, true) === 0x06054b50) {
      eocdOffset = i;
      break;
    }
  }
  if (eocdOffset < 0) {
    throw new Error("This file is not a valid .xlsx workbook (ZIP header missing).");
  }

  const cdCount = view.getUint16(eocdOffset + 10, true);
  if (cdCount > MAX_ZIP_ENTRIES) {
    throw new Error("This .xlsx file contains too many internal entries and was rejected for safety.");
  }
  let cdPos = view.getUint32(eocdOffset + 16, true);
  const entries = new Map();

  for (let i = 0; i < cdCount; i++) {
    if (cdPos + 46 > bytes.length || view.getUint32(cdPos, true) !== 0x02014b50) {
      break;
    }
    const method = view.getUint16(cdPos + 10, true);
    const compSize = view.getUint32(cdPos + 20, true);
    const uncompSize = view.getUint32(cdPos + 24, true);
    const nameLen = view.getUint16(cdPos + 28, true);
    const extraLen = view.getUint16(cdPos + 30, true);
    const commentLen = view.getUint16(cdPos + 32, true);
    const localOffset = view.getUint32(cdPos + 42, true);

    if (uncompSize > MAX_INFLATED_BYTES) {
      throw new Error("This .xlsx file expands beyond the safe size limit and was rejected.");
    }

    const name = TEXT_DECODER.decode(bytes.subarray(cdPos + 46, cdPos + 46 + nameLen));
    cdPos += 46 + nameLen + extraLen + commentLen;

    entries.set(name, { method, compSize, uncompSize, localOffset });
  }

  async function extractText(name) {
    // Support case-insensitive fallback for quirky zip paths
    let meta = entries.get(name);
    if (!meta) {
      const lower = name.toLowerCase();
      for (const [k, v] of entries.entries()) {
        if (k.toLowerCase() === lower) {
          meta = v;
          break;
        }
      }
    }
    if (!meta) return null;

    const lPos = meta.localOffset;
    if (lPos + 30 > bytes.length || view.getUint32(lPos, true) !== 0x04034b50) {
      throw new Error(`Corrupted ZIP entry: ${name}`);
    }
    const lNameLen = view.getUint16(lPos + 26, true);
    const lExtraLen = view.getUint16(lPos + 28, true);
    const dataStart = lPos + 30 + lNameLen + lExtraLen;
    if (dataStart + meta.compSize > bytes.length) {
      throw new Error(`Corrupted ZIP entry bounds: ${name}`);
    }
    const raw = bytes.subarray(dataStart, dataStart + meta.compSize);

    if (meta.method === 0) {
      return TEXT_DECODER.decode(raw);
    }
    if (meta.method === 8) {
      const inflated = await inflateRawBytes(raw);
      if (inflated.length > MAX_INFLATED_BYTES) {
        throw new Error("Decompressed worksheet exceeded safe size limit.");
      }
      return TEXT_DECODER.decode(inflated);
    }
    throw new Error(`Unsupported .xlsx compression method (${meta.method}). Please re-save as .xlsx or .csv.`);
  }

  return { entryNames: Array.from(entries.keys()), extractText };
}

function parseSharedStrings(xml) {
  if (!xml) return [];
  const strings = [];
  const siRe = /<(?:\w+:)?si(?:\s[^>]*)?>([\s\S]*?)<\/(?:\w+:)?si>/g;
  let m;
  while ((m = siRe.exec(xml)) !== null) {
    const body = m[1];
    const tRe = /<(?:\w+:)?t(?:\s[^>]*)?>([\s\S]*?)<\/(?:\w+:)?t>/g;
    let combined = "";
    let tm;
    while ((tm = tRe.exec(body)) !== null) {
      combined += unescapeXml(tm[1]);
    }
    strings.push(combined);
  }
  return strings;
}

function getAttr(attrStr, name) {
  const re = new RegExp(`(?:^|\\s)${name}\\s*=\\s*"([^"]*)"`);
  const m = attrStr.match(re);
  return m ? unescapeXml(m[1]) : null;
}

function parseWorkbookSheets(workbookXml, relsXml) {
  const relMap = new Map();
  if (relsXml) {
    const relRe = /<(?:\w+:)?Relationship\s+([^>]*?)\/?>(?:<\/(?:\w+:)?Relationship>)?/g;
    let rm;
    while ((rm = relRe.exec(relsXml)) !== null) {
      const id = getAttr(rm[1], "Id");
      const target = getAttr(rm[1], "Target");
      if (id && target) {
        let normalized = target.replace(/^\/+/, "");
        if (!normalized.startsWith("xl/")) normalized = `xl/${normalized}`;
        relMap.set(id, normalized);
      }
    }
  }
  const sheets = [];
  if (workbookXml) {
    const sRe = /<(?:\w+:)?sheet\s+([^>]*?)\/?>(?:<\/(?:\w+:)?sheet>)?/g;
    let sm;
    while ((sm = sRe.exec(workbookXml)) !== null) {
      const name = getAttr(sm[1], "name") || "Sheet";
      const rId = getAttr(sm[1], "r:id") || getAttr(sm[1], "id");
      const target = rId ? relMap.get(rId) : null;
      sheets.push({ name, path: target || "xl/worksheets/sheet1.xml" });
    }
  }
  return sheets;
}

function parseSheetXml(sheetXml, sharedStrings) {
  const rows = [];
  const rowRe = /<(?:\w+:)?row(\s[^>]*)?>([\s\S]*?)<\/(?:\w+:)?row>/g;
  let rm;
  let nextRowIdx = 0;
  while ((rm = rowRe.exec(sheetXml)) !== null) {
    const rowAttrs = rm[1] || "";
    const rowBody = rm[2];
    const rAttr = getAttr(rowAttrs, "r");
    let rowIdx = nextRowIdx;
    if (rAttr) {
      const parsedRowNum = parseInt(rAttr, 10);
      if (Number.isFinite(parsedRowNum) && parsedRowNum >= 1) {
        rowIdx = parsedRowNum - 1;
      }
    }
    nextRowIdx = rowIdx + 1;

    const rowArr = [];
    const cellRe = /<(?:\w+:)?c(\s[^>]*)?(\/>|>([\s\S]*?)<\/(?:\w+:)?c>)/g;
    let cm;
    let nextCol = 0;
    while ((cm = cellRe.exec(rowBody)) !== null) {
      const attrs = cm[1] || "";
      const body = cm[3] || "";
      const ref = getAttr(attrs, "r");
      let colIdx = nextCol;
      if (ref) {
        const letters = ref.replace(/\d+/g, "");
        if (letters) colIdx = colLetterToIndex(letters);
      }
      nextCol = colIdx + 1;
      const type = getAttr(attrs, "t");
      let value = "";

      if (type === "s") {
        const vMatch = body.match(/<(?:\w+:)?v[^>]*>([\s\S]*?)<\/(?:\w+:)?v>/);
        if (vMatch) {
          const idx = parseInt(vMatch[1].trim(), 10);
          value = sharedStrings[idx] ?? "";
        }
      } else if (type === "inlineStr") {
        const tRe = /<(?:\w+:)?t(?:\s[^>]*)?>([\s\S]*?)<\/(?:\w+:)?t>/g;
        let tm;
        while ((tm = tRe.exec(body)) !== null) {
          value += unescapeXml(tm[1]);
        }
      } else if (type === "str") {
        const vMatch = body.match(/<(?:\w+:)?v[^>]*>([\s\S]*?)<\/(?:\w+:)?v>/);
        value = vMatch ? unescapeXml(vMatch[1]) : "";
      } else if (type === "b") {
        const vMatch = body.match(/<(?:\w+:)?v[^>]*>([\s\S]*?)<\/(?:\w+:)?v>/);
        value = vMatch && vMatch[1].trim() === "1" ? "TRUE" : "FALSE";
      } else {
        const vMatch = body.match(/<(?:\w+:)?v[^>]*>([\s\S]*?)<\/(?:\w+:)?v>/);
        value = vMatch ? unescapeXml(vMatch[1].trim()) : "";
      }
      rowArr[colIdx] = value;
    }
    // Fill sparse slots with ""
    for (let c = 0; c < rowArr.length; c++) {
      if (rowArr[c] === undefined) rowArr[c] = "";
    }
    rows[rowIdx] = rowArr;
  }

  // Fill sparse row indices with [] so 1-based Excel row numbers stay exact
  for (let r = 0; r < rows.length; r++) {
    if (rows[r] === undefined) rows[r] = [];
  }
  // Drop trailing completely empty rows (matching CSV parser behavior)
  while (rows.length > 0 && rows[rows.length - 1].every((c) => String(c ?? "").trim() === "")) {
    rows.pop();
  }
  return rows;
}

export async function readXlsxBuffer(arrayBuffer, preferredSheetName) {
  const zip = await readZipEntries(arrayBuffer);
  const [workbookXml, relsXml, sharedXml] = await Promise.all([
    zip.extractText("xl/workbook.xml"),
    zip.extractText("xl/_rels/workbook.xml.rels"),
    zip.extractText("xl/sharedStrings.xml")
  ]);

  const sharedStrings = parseSharedStrings(sharedXml);
  const sheets = parseWorkbookSheets(workbookXml, relsXml);
  let targetSheet = null;
  let sheetWarning = null;

  if (preferredSheetName && sheets.length > 0) {
    targetSheet = sheets.find((s) => s.name.trim().toLowerCase() === preferredSheetName.trim().toLowerCase());
    if (!targetSheet) {
      targetSheet = sheets[0];
      sheetWarning = `Sheet "${preferredSheetName}" was not found; reading "${targetSheet.name}" instead.`;
    }
  } else if (sheets.length > 0) {
    targetSheet = sheets[0];
  } else {
    targetSheet = { name: "Sheet1", path: "xl/worksheets/sheet1.xml" };
  }

  const sheetXml = await zip.extractText(targetSheet.path);
  if (!sheetXml) {
    throw new Error(`Could not find worksheet "${targetSheet.name}" inside this .xlsx file.`);
  }

  const rows = parseSheetXml(sheetXml, sharedStrings);
  return {
    sheetName: targetSheet.name,
    availableSheets: sheets.map((s) => s.name),
    rows,
    sheetWarning
  };
}

function sanitizeSpreadsheetRows(rows) {
  if (rows.length > MAX_SPREADSHEET_ROWS + 1) {
    throw new Error(`This spreadsheet has ${rows.length} rows, which exceeds the safe limit of ${MAX_SPREADSHEET_ROWS} rows.`);
  }
  return rows.map((row) =>
    Array.isArray(row)
      ? row.map((cell) => String(cell ?? "").replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, ""))
      : []
  );
}

export async function readSpreadsheetInput(input, fileName, preferredSheetName) {
  const lowerName = String(fileName || "").toLowerCase();
  if (lowerName.endsWith(".csv")) {
    const text =
      typeof input === "string"
        ? input
        : TEXT_DECODER.decode(input instanceof Uint8Array ? input : new Uint8Array(input));
    if (text.length > 12 * 1024 * 1024) {
      throw new Error("CSV file is too large to process safely (max 10 MB).");
    }
    return {
      format: "csv",
      sheetName: "CSV",
      availableSheets: ["CSV"],
      rows: sanitizeSpreadsheetRows(parseCsvText(text)),
      sheetWarning: null
    };
  }
  if (lowerName.endsWith(".xlsx")) {
    const result = await readXlsxBuffer(input, preferredSheetName);
    return { format: "xlsx", ...result, rows: sanitizeSpreadsheetRows(result.rows) };
  }
  throw new Error(
    `Unsupported file "${fileName}". Please upload exactly ONE .xlsx or .csv file.`
  );
}
