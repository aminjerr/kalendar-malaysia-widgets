const path = require('path');
const express = require('express');

const app = express();
const PORT = Number(process.env.PORT) || 3000;
const HOST = '0.0.0.0';
const WWW_DIR = path.join(__dirname, 'www');
const DOWNLOADS_DIR = path.join(__dirname, 'downloads');

app.use('/downloads', express.static(DOWNLOADS_DIR, {
  setHeaders(res, filePath) {
    res.setHeader('Content-Disposition', `attachment; filename="${path.basename(filePath)}"`);
  },
}));

app.use(express.static(WWW_DIR, {
  index: 'index.html',
  setHeaders(res, filePath) {
    if (filePath.endsWith('sw.js')) {
      res.setHeader('Cache-Control', 'no-cache');
    }
  },
}));

app.use((req, res, next) => {
  if (req.method !== 'GET' && req.method !== 'HEAD') return next();
  res.sendFile(path.join(WWW_DIR, 'index.html'));
});

app.listen(PORT, HOST, () => {
  console.log(`KALENDAR MALAYSIA running at http://${HOST}:${PORT}`);
});
