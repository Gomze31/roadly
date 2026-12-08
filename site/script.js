// Roadly — site de présentation. Aucun traqueur, aucune dépendance : deux améliorations progressives.
(() => {
  "use strict";

  // 1. Horizon : le ruban de l'application sert de progression de lecture.
  const done = document.getElementById("horizon-done");
  const car = document.getElementById("horizon-car");
  const links = [...document.querySelectorAll(".top-nav a")];
  const stops = links.map((a) => document.querySelector(a.getAttribute("href"))).filter(Boolean);
  let queued = false;
  const paint = () => {
    queued = false;
    const max = document.documentElement.scrollHeight - innerHeight;
    const ratio = max > 0 ? Math.min(1, Math.max(0, scrollY / max)) : 0;
    done.style.width = `${ratio * 100}%`;
    car.style.left = `${ratio * 100}%`;
    const line = scrollY + innerHeight * 0.35;
    let current = null;
    for (const s of stops) if (s.offsetTop <= line) current = s;
    for (const a of links) {
      if (current && a.getAttribute("href") === `#${current.id}`) a.setAttribute("aria-current", "true");
      else a.removeAttribute("aria-current");
    }
  };
  const onScroll = () => { if (!queued) { queued = true; requestAnimationFrame(paint); } };
  addEventListener("scroll", onScroll, { passive: true });
  addEventListener("resize", onScroll, { passive: true });
  paint();

  // 2. Dernière version : lien direct vers l'APK, numéro et taille. Sans réponse de GitHub, les liens d'origine restent valables.
  const REPO = "Gomze31/roadly";
  const ASSET = /^roadly-[0-9][0-9A-Za-z.\-]*\.apk$/;
  const HOST = `https://github.com/${REPO}/releases/download/`;
  const setText = (id, text) => { const el = document.getElementById(id); if (el) el.textContent = text; };
  fetch(`https://api.github.com/repos/${REPO}/releases/latest`, { headers: { Accept: "application/vnd.github+json" } })
    .then((r) => (r.ok ? r.json() : Promise.reject(new Error(String(r.status)))))
    .then((rel) => {
      const apk = (rel.assets || []).find((a) => ASSET.test(a.name));
      const version = String(rel.tag_name || "").replace(/^v/, "");
      // Le lien n'est remplacé que s'il pointe bien vers les fichiers de version du dépôt officiel.
      if (!apk || !/^[0-9][0-9A-Za-z.\-]*$/.test(version) || !String(apk.browser_download_url).startsWith(HOST)) return;
      const mo = Math.round(apk.size / 1048576);
      const date = new Date(rel.published_at);
      const when = isNaN(date) ? "" : ` du ${date.toLocaleDateString("fr-FR", { day: "numeric", month: "long", year: "numeric" })}`;
      for (const id of ["dl-hero", "dl-main"]) {
        const a = document.getElementById(id);
        if (a) a.href = apk.browser_download_url;
      }
      setText("dl-version", `Roadly ${version} · ${mo} Mo`);
      setText("dl-title", `Roadly ${version}`);
      setText("dl-detail", `Version${when}. Fichier APK signé de ${mo} Mo, pour Android 10 ou plus récent. Les services Google Play sont nécessaires pour la localisation.`);
    })
    .catch(() => { /* hors ligne ou quota de l'API : la page reste complète */ });
})();
