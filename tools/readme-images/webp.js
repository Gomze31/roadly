// Convertit des PNG en WebP (qualité 0.86), avec largeur facultative : node webp.js <largeur|0> <entrée.png> <sortie.webp|.png> ...
const { chromium } = require('playwright'); const fs = require('fs');
(async () => { const [w, ...a] = process.argv.slice(2); const b = await chromium.launch(); const p = await b.newPage();
  for (let k = 0; k < a.length; k += 2) { const type = a[k + 1].endsWith('.webp') ? 'image/webp' : 'image/png';
    const url = await p.evaluate(async ({ src, w, type }) => { const i = new Image(); i.src = 'data:image/png;base64,' + src; await i.decode();
      const c = document.createElement('canvas'); c.width = +w || i.width; c.height = Math.round(i.height * c.width / i.width);
      const x = c.getContext('2d'); x.imageSmoothingQuality = 'high'; x.drawImage(i, 0, 0, c.width, c.height); return c.toDataURL(type, 0.86); },
      { src: fs.readFileSync(a[k]).toString('base64'), w, type }); fs.writeFileSync(a[k + 1], Buffer.from(url.split(',')[1], 'base64')); }
  await b.close(); })();