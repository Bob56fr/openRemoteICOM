// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
// Écrans du poste, communs à toutes les langues : les libellés du poste restent en anglais.
{
/* Écrans du poste. type : liste (4 lignes au plus), menu, clavier.
   lignes : [libellé, valeur] ; ico : petite icône de catégorie ; tap : index de la ligne à toucher ;
   sel : index de la ligne surlignée (par défaut = tap) ; page : « 1/3 » ou null si inconnue. */
const ECRANS = {
  menu:     {type:'menu', tap:'SET'},
  set2:     {type:'liste', titre:'SET', page:'2/3', ico:true, lignes:[['Network'],['Display'],['Time Set'],['SD Card']], tap:0},
  remote1:  {type:'liste', titre:'Remote Settings', page:'1/3', lignes:[['Network Control','OFF'],['Power OFF Setting (for Remote Control)','Only Shutdown'],['Control Port (UDP)','50001'],['Serial Port (UDP)','50002']], tap:0},
  remote2:  {type:'liste', titre:'Remote Settings', page:'2/3', lignes:[['Audio Port (UDP)','50003'],['Internet Access Line','FTTH'],['Network User1'],['Network User2']], tap:2},
  user1:    {type:'liste', titre:'Network User1', page:'1/1', lignes:[['Network User1 ID','F4XYZ'],['Network User1 Password','********'],['Network User1 Administrator','YES']], tap:0},
  clavier:  {type:'clavier', titre:'Network User1 ID', texte:'F4XYZ'},
  choixnc:  {type:'liste', titre:'Network Control', page:'1/1', lignes:[['OFF'],['ON']], tap:1},
  function: {type:'liste', titre:'Function', page:null, lignes:[['TX Delay'],['Tuner'],['Time-Out Timer (CI-V)','OFF'],['RTTY Mark Frequency','2125']], tap:2},
  choixtot: {type:'liste', titre:'Time-Out Timer (CI-V)', page:'1/2', lignes:[['OFF'],['3min'],['5min'],['10min']], tap:1},
  quick:    {type:'liste', titre:'Quick Menu', page:'1/1', lignes:[['Meter Select'],['IP Information'],[''],['']], tap:1},
  ipinfo:   {type:'liste', titre:'IP Information', page:'1/2', lignes:[['IP Address','192.168.1.50'],['Subnet Mask','255.255.255.0'],['Default Gateway','192.168.1.1'],['Primary DNS Server','192.168.1.1']], tap:-1, sel:0}
};
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const barre = (t, p) => `<div class="barre"><b>${esc(t)}</b><i>${esc(p ?? '')}</i></div>`;
const liste = e => {
  const sel = e.sel ?? e.tap;
  const rows = [0,1,2,3].map(i => {
    const l = e.lignes[i];
    if (!l) return '<div class="lg"></div>';
    const cls = ['lg', i === sel ? 'sel' : '', i === e.tap ? 'tap' : '', e.ico ? 'ico' : ''].join(' ');
    const val = l[1] ? `<span>${esc(l[1])}</span>` : '';
    return e.ico ? `<div class="${cls}"><em class="pic"></em><div>${esc(l[0])}</div></div>` : `<div class="${cls}">${esc(l[0])}${val}</div>`;
  }).join('');
  return barre(e.titre, e.page) + `<div class="corps"><div class="lignes">${rows}</div><div class="bout"><div class="bt">▲</div><div class="bt">▼</div><div class="bt">↩</div></div></div>`;
};
const menu = e => {
  const noms = ['SCOPE','AUDIO','KEYER /DECODE','METER','SWR','MEMORY','SCAN','MPAD','RECORD','SET'];
  const t = noms.map(n => `<div class="tuile${n === e.tap ? ' sel tap' : ''}"><em class="pic"></em>${esc(n)}</div>`).join('');
  return barre('Menu', '') + `<div class="grille">${t}<div class="bas"><span>⚙</span><span>① ②</span><div class="bt">↩</div></div></div>`;
};
const clavier = e => {
  const r = (keys, cols) => `<div class="rang" style="grid-template-columns:${cols}">${keys.map(k => `<div class="k${k[1] ? ' f' : ''}${k[2] ? ' sel' : ''}">${esc(k[0])}</div>`).join('')}</div>`;
  const L = s => s.split('').map(c => [c]);
  return barre(e.titre, '') + `<div class="clav">
    <div class="saisie"><div class="k f">←</div><div><u>${esc(e.texte)}</u></div><div class="k f">→</div></div>
    ${r([...L('qwertyuiop'),['CLR',1]], 'repeat(10,1fr) 1.6fr')}
    ${r([...L('asdfghjkl'),['[ab]',1]], 'repeat(9,1fr) 1.6fr')}
    ${r([['⇧',1],...L('zxcvbnm'),['ENT',1,1]], '1.3fr repeat(7,1fr) 1.6fr')}
    ${r([['ab⇔12',1],['@'],['/'],['SPACE'],[','],['.'],['↩',1]], '1.6fr 1fr 1fr 3fr 1fr 1fr 1.6fr')}
  </div>`;
};
const rendre = {liste, menu, clavier};
const nomEcran = {fr: 'Écran du poste', en: 'Transceiver screen', de: 'Display des Transceivers', es: 'Pantalla del transceptor'}[document.documentElement.lang] || 'Transceiver screen';
document.querySelectorAll('.ortt [data-ecran]').forEach(el => {
  const e = ECRANS[el.dataset.ecran];
  if (!e) return;
  el.innerHTML = `<div class="ecr" role="img" aria-label="${esc(nomEcran + ' : ' + (e.titre || 'Menu'))}">${rendre[e.type](e)}</div>`;
});
/* Dans un iframe (WordPress) : envoie la hauteur de la page à la page parente, qui ajuste l'iframe. */
if (window.parent !== window) {
  const envoyer = () => window.parent.postMessage({ortt: 'hauteur', h: document.documentElement.scrollHeight}, '*');
  const obsHauteur = new ResizeObserver(envoyer);
  obsHauteur.observe(document.body);
  window.addEventListener('load', envoyer);
}
}
