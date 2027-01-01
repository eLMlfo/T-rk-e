// Muay Thai: sağlak duruş, rakip +z yönünde. Hareketler gerçek insan kayıtlarıdır (mocap.js).
const FT = [
  { id: 'gar', n: 'Duruş ve gard', th: 'Jot muay', g: 'Temel', say: 'gard', yaw: 0.6, p: [], s: ['omuz', 'onbacak', 'baldir'],
    m: { seq: ['gar'], sp: 1, rest: 0.15 },
    how: ['Sol ayak önde, sağ ayak omuz genişliğinde arkada, ucu 45 derece dışa.', 'Arka topuk yerden bir kâğıt kalınlığı kalksın.', 'Eller kaş hizasında, dirsekler kaburgayı kapatsın.', 'Çene aşağıda, omuzlar gevşek, nefes al.'],
    gap: 'Yorulunca eller iner. Her kombinasyon gardda biter, bunu alışkanlık yap.', nx: 'Adımlama' },
  { id: 'adm', n: 'Adımlama', th: 'Yang', g: 'Temel', say: 'adım at', yaw: 1.1, p: ['baldir'], s: ['onbacak'],
    m: { seq: ['adm'], sp: 1, rest: 0.7 },
    how: ['İleri giderken önce ön ayak, geri giderken önce arka ayak.', 'Ayaklar birbirine yaklaşmasın, çapraz olmasın.', 'Zıplama, kay. Kafan hep aynı yükseklikte.'],
    gap: 'Ayaklar yan yana gelirse dengen biter, o anda teep yersin.', nx: 'Jab' },

  { id: 'jab', n: 'Jab', th: 'Mat trong', g: 'Yumruk', say: 'ceb', yaw: 1.1, p: ['omuz', 'triceps'], s: ['gogus'],
    m: { seq: ['jab'], sp: 1.35, rest: 0.7 },
    how: ['Sol elini dümdüz çıkar, son anda yumruğu çevir.', 'Omzun çeneni kapatsın.', 'Sağ el yanağında kalsın.', 'Çıktığı hızda aynı yoldan geri gelsin.'],
    gap: 'Sol el aşağıdan dönerse sağ direkt yersin.', nx: 'Direkt ya da low kick' },
  { id: 'dir', n: 'Direkt (sağ düz)', th: 'Mat dtrong', g: 'Yumruk', say: 'direkt', yaw: -1.0, p: ['omuz', 'gogus', 'triceps'], s: ['kalca', 'karin'],
    m: { seq: ['dir'], sp: 1.35, rest: 0.7 },
    how: ['Güç arka ayaktan gelir: topuğu dışa çevir.', 'Kalça, omuz, yumruk sırayla döner.', 'Sol el yüzüne geri gelsin.', 'Ağırlığın öne geçsin ama burnun ön dizini geçmesin.'],
    gap: 'Öne düşersen diz ve dirsek yersin. Vurup geri otur.', nx: 'Sol kroşe ya da sol diz' },
  { id: 'kro', n: 'Sol kroşe', th: 'Mat wiang', g: 'Yumruk', say: 'kroşe', yaw: 0.5, p: ['gogus', 'omuz'], s: ['karin', 'kalca'],
    m: { seq: ['kro'], sp: 1.35, rest: 0.7 },
    how: ['Dirsek 90 derece ve yumrukla aynı yükseklikte.', 'Ön ayağın ucunda içe dön.', 'Kolunla değil gövdenle savur.', 'Hedefi geçince dur, savrulma.'],
    gap: 'Açılırken yüzün boşta. Önce bir düz yumrukla kapat, sonra kroşe.', nx: 'Sağ low kick' },
  { id: 'apa', n: 'Sağ aparkat', th: 'Mat seuy', g: 'Yumruk', say: 'aparkat', yaw: -0.9, p: ['biceps', 'omuz'], s: ['kalca', 'karin', 'onbacak'],
    m: { seq: ['apa'], sp: 1.35, rest: 0.7 },
    how: ['Dizini kır, omzunu düşür.', 'Bacaktan yukarı it, avuç sana baksın.', 'Kısa mesafede, çeneye ve karına.', 'Sol el yanağında.'],
    gap: 'Eli bel hizasına düşürme, karşıdan kroşe gelir.', nx: 'Sol kroşe' },
  { id: 'gov', n: 'Gövdeye sol kroşe', th: 'Mat lam tua', g: 'Yumruk', say: 'gövde', yaw: 0.5, p: ['gogus', 'omuz'], s: ['karin', 'onbacak'],
    m: { seq: ['gov'], sp: 1.35, rest: 0.7 },
    how: ['Belden değil dizden alçal.', 'Hedef rakibin sağ kaburgasının altı.', 'Gözün hep yukarıda.', 'Sağ el şakağında.'],
    gap: 'Başın öne düşerse diz yersin.', nx: 'Yukarı sol kroşe' },

  { id: 'tep', n: 'Ön teep', th: 'Teep', g: 'Tekme', say: 'tip', yaw: 1.3, p: ['onbacak', 'karin'], s: ['kalca'],
    m: { seq: ['tep'], sp: 1.35, rest: 0.7 },
    how: ['Önce diz yukarı, sonra kalçayı ileri it.', 'Ayak ucunun altıyla (topuk değil) göbeğe bas.', 'Destek ayağının ucunda hafif yüksel.', 'Bacağı aynı yoldan geri çek, öne düşme.'],
    gap: 'Ayağını geç çekersen tutulur.', nx: 'Direkt ya da sağ gövde tekmesi' },
  { id: 'low', n: 'Sağ low kick', th: 'Tae kha', g: 'Tekme', say: 'lov kik', yaw: -0.7, p: ['kalca', 'onbacak'], s: ['karin', 'baldir'],
    m: { seq: ['low'], sp: 1.35, rest: 0.7 },
    how: ['Ön ayağı 45 derece dışa bas, kalça yolu açılsın.', 'Ayakla değil kaval kemiğinin altıyla vur.', 'Kalçayı çevir, bacağı savur.', 'Hedef dizin bir karış üstü, hafif aşağı doğru.'],
    gap: 'Önünde yumruk yoksa kolay bloklanır. Jab ya da direktle gözünü kapat.', nx: 'Direkt, sol kroşe' },
  { id: 'gvt', n: 'Sağ gövde tekmesi', th: 'Tae tat', g: 'Tekme', say: 'sağ tekme', yaw: -0.5, p: ['kalca', 'onbacak'], s: ['karin', 'baldir', 'sirt'],
    m: { seq: ['gvt'], sp: 1.35, rest: 0.7 },
    how: ['Sol ayakla dışa küçük bir adım at.', 'Parmak ucunda yüksel, topuğun hedefe baksın.', 'Sağ kol aşağı savrulur, sol el yüzde.', 'Kaval kemiğiyle kaburgaya ya da kola vur.'],
    gap: 'Destek ayağın dönmezse güç çıkmaz, dizini de yorar.', nx: 'Aynı tekme tekrar ya da direkt' },
  { id: 'swi', n: 'Switch kick (sol)', th: 'Tae sub', g: 'Tekme', say: 'sviç kik', yaw: 0.5, p: ['kalca', 'onbacak'], s: ['karin', 'baldir'], loud: 1,
    m: { seq: ['swi'], sp: 1.35, rest: 0.7 },
    how: ['Ayakları yerinde hızlıca değiştir, zıplama yüksek olmasın.', 'Yeni arkadaki sol bacakla hemen vur.', 'Sol kol aşağı savrulur, sağ el yüzde.', 'Değişim ve tekme tek hareket gibi olsun.'],
    gap: 'Değişimi belli edersen direkt yersin. Jabın arkasına sakla.', nx: 'Direkt' },
  { id: 'kaf', n: 'Kafa tekmesi', th: 'Tae kan kor', g: 'Tekme', say: 'yüksek tekme', yaw: -0.5, p: ['kalca', 'onbacak'], s: ['karin', 'sirt', 'baldir'],
    m: { seq: ['kaf'], sp: 1.35, rest: 0.7 },
    how: ['Gövde tekmesiyle aynı başlar, rakip ayırt edemez.', 'Yüksekliği esneklik verir, zorlama.', 'Önce bel hizasında kusursuz yap, sonra haftalar içinde yükselt.'],
    gap: 'Isınmadan deneme, kasık çekmesi yaparsın.', nx: 'Gard ve geri adım' },

  { id: 'duz', n: 'Sağ düz diz', th: 'Khao trong', g: 'Diz', say: 'diz', yaw: -1.1, p: ['kalca', 'onbacak', 'karin'], s: ['sirt'],
    m: { seq: ['duz'], sp: 1.35, rest: 0.7 },
    how: ['Başı aşağı ve kendine çek.', 'Diz yukarı değil ileri gider, mızrak gibi.', 'Parmak ucunda yüksel, kalçayı it.', 'Ayak ucunu aşağı uzat.'],
    gap: 'Kalçan geride kalırsa itilir ve düşersin.', nx: 'Sol diz ya da dirsek' },
  { id: 'cap', n: 'Çapraz diz', th: 'Khao chiang', g: 'Diz', say: 'çapraz diz', yaw: -0.6, p: ['kalca', 'karin'], s: ['onbacak'],
    m: { seq: ['cap'], sp: 1.35, rest: 0.7 },
    how: ['Dizi yandan aç, içe çevirerek kaburgaya sok.', 'Kalça diziyle birlikte dönsün.', 'Clinch içinde kısa mesafe silahı.'],
    gap: 'Dizi açarken dengen tek ayakta, rakibi bırakma.', nx: 'Diğer diz' },

  { id: 'yat', n: 'Yatay dirsek (sağ)', th: 'Sok tat', g: 'Dirsek', say: 'dirsek', yaw: -0.6, p: ['omuz', 'gogus'], s: ['karin', 'kalca'],
    m: { seq: ['yat'], sp: 1.35, rest: 0.7 },
    how: ['El açık ve gevşek, göğsüne yakın.', 'Dirsek ucuyla, bıçak gibi yatay kes.', 'Kalça ve omuz birlikte döner.', 'Ancak çok yakınken: yumruk mesafesinin yarısı.'],
    gap: 'Uzaktan deneme, boşa gider ve kroşe yersin.', nx: 'Sol diz ya da ters dirsek' },
  { id: 'yuk', n: 'Yukarı dirsek (sağ)', th: 'Sok ngat', g: 'Dirsek', say: 'yukarı dirsek', yaw: -1.1, p: ['omuz'], s: ['onbacak', 'kalca', 'karin'],
    m: { seq: ['yuk'], sp: 1.35, rest: 0.7 },
    how: ['Elini kulağının yanından geçir.', 'Dirsek gardın arasından dümdüz yukarı.', 'Bacaklarla it.'],
    gap: 'Diğer elin yüzünden ayrılmasın.', nx: 'Aşağı dirsek' },
  { id: 'asa', n: 'Aşağı dirsek (sağ)', th: 'Sok sap', g: 'Dirsek', say: 'aşağı dirsek', yaw: -0.8, p: ['omuz', 'sirt'], s: ['karin'],
    m: { seq: ['asa'], sp: 1.35, rest: 0.7 },
    how: ['Dirseği başının üstüne kaldır.', 'Yukarıdan aşağı çapraz indir.', 'Dizini kırıp ağırlığını kat.'],
    gap: 'Kol yukarıdayken kaburgan açık, hızlı ol.', nx: 'Diz' },

  { id: 'blo', n: 'Tekme bloğu (check)', th: 'Yok bang', g: 'Savunma', say: 'blok', yaw: 0.6, p: ['onbacak', 'karin'], s: ['omuz'],
    m: { seq: ['blo'], sp: 1.35, rest: 0.7 },
    how: ['Dizini 45 derece dışa kaldır, dirseğine değsin.', 'Ayak ucunu yukarı çek, kaval kemiğin sertleşsin.', 'Gövden dik, destek bacağı hafif bükük.'],
    gap: 'Geç kalırsan uyluğun yer. Ayağı indirir indirmez cevap ver.', nx: 'Direkt ya da aynı bacakla teep' },
  { id: 'sli', n: 'Kafa kaçırma (slip)', th: 'Lop', g: 'Savunma', say: 'kaç', yaw: 0.2, p: ['karin'], s: ['onbacak', 'kalca'],
    m: { seq: ['sli'], sp: 1, rest: 0.7 },
    how: ['Başını değil gövdeni birlikte kaydır.', 'Sadece bir kafa genişliği, fazlası dengeni bozar.', 'Dizler yaylansın, gözün rakipte.'],
    gap: 'Belden öne eğilme, Muay Thai\'de diz ve tekme yersin.', nx: 'Kaçtığın taraftan yumruk' },
  { id: 'geri', n: 'Geri yaslanma', th: 'En lang', g: 'Savunma', say: 'yaslan', yaw: 1.2, p: ['karin'], s: ['onbacak', 'kalca'],
    m: { seq: ['geri'], sp: 1.35, rest: 0.7 },
    how: ['Ağırlığı arka ayağa al, gövdeyi geri yasla.', 'Ayakların yerinden oynamasın.', 'Tekme önünden geçer geçmez geri gel ve vur.'],
    gap: 'Yaslanıp kalırsan ikinci tekme yakalar.', nx: 'Sağ gövde tekmesi' },
  { id: 'par', n: 'El ile savma', th: 'Pat', g: 'Savunma', say: 'sav', yaw: -0.5, p: ['omuz', 'onkol'], s: ['gogus'],
    m: { seq: ['par'], sp: 1.35, rest: 0.7 },
    how: ['Gelen jabı sağ avucunla küçük bir hareketle yana it.', 'Elini uzatma, sana gelmesini bekle.', 'Bir karış yeter.'],
    gap: 'Uzağa uzanırsan aldatmaya düşersin.', nx: 'Hemen jab' }
];
FT.forEach(t => { t.eq = 'bw'; t.th_ = t.th; t.th = 1; });
const TX = Object.fromEntries(FT.map(t => [t.id, t]));
const KICK = new Set(FT.filter(t => t.g === 'Tekme' || t.g === 'Diz' || t.id === 'blo').map(t => t.id));

// 12 haftalık yol: f haftanın teknikleri, c kombinasyonlar
const WKS = [
  { n: 'Pas atma', d: 'Duruş, gard, jab', f: ['gar', 'adm', 'jab'], c: [['jab'], ['jab', 'jab'], ['adm', 'jab'], ['jab', 'adm']], t: 'Uzun aradan sonra ilk iş refleksi uyandırmak. Hız yok, temizlik var.' },
  { n: 'Düz yumruklar', d: 'Direkt ve teep', f: ['dir', 'tep'], c: [['jab', 'dir'], ['jab', 'jab', 'dir'], ['jab', 'tep'], ['tep', 'jab', 'dir']], t: 'Direktte topuğunu çevir, gücün oradan gelecek.' },
  { n: 'Kroşe ve kaçış', d: 'Sol kroşe, kafa kaçırma', f: ['kro', 'sli'], c: [['jab', 'dir', 'kro'], ['sli', 'dir'], ['jab', 'sli', 'kro'], ['dir', 'kro', 'dir']], t: 'Kaçışı küçük tut, kaçtığın taraftan vur.' },
  { n: 'Yakın yumruk', d: 'Aparkat, gövdeye kroşe', f: ['apa', 'gov'], c: [['jab', 'dir', 'gov'], ['gov', 'kro'], ['jab', 'apa', 'kro'], ['par', 'jab', 'dir']], t: 'Gövdeye inerken belini değil dizini kır.' },
  { n: 'Low kick', d: 'Low kick ve blok', f: ['low', 'blo'], c: [['jab', 'dir', 'low'], ['kro', 'low'], ['blo', 'dir'], ['blo', 'jab', 'dir', 'low']], t: 'Rauntlar 3 dakikaya çıktı. Tekmeden önce ön ayağını dışa aç.' },
  { n: 'Gövde tekmesi', d: 'Sağ tekme, switch kick', f: ['gvt', 'swi', 'geri'], c: [['jab', 'gvt'], ['jab', 'dir', 'swi'], ['geri', 'gvt'], ['tep', 'gvt'], ['dir', 'kro', 'gvt']], t: 'Destek topuğun hedefe bakmıyorsa tekme yarımdır.' },
  { n: 'Düz diz', d: 'Clinch girişi ve diz', f: ['duz'], c: [['jab', 'dir', 'duz'], ['kro', 'duz'], ['blo', 'dir', 'duz'], ['duz', 'duz']], t: 'Diz yukarı değil ileri gider.' },
  { n: 'Çapraz diz', d: 'Kısa mesafe baskı', f: ['cap', 'duz'], c: [['duz', 'cap'], ['jab', 'dir', 'cap'], ['gov', 'kro', 'duz'], ['tep', 'duz']], t: 'Clinch\'te dik dur, kalçanı yakın tut.' },
  { n: 'Dirseğe giriş', d: 'Yatay ve yukarı dirsek', f: ['yat', 'yuk'], c: [['jab', 'dir', 'yat'], ['jab', 'yat'], ['kro', 'yuk'], ['par', 'yat'], ['yat', 'duz']], t: 'Dirsek yumruğun yarı mesafesidir. Önce yaklaş.' },
  { n: 'Aşağı dirsek', d: 'Üç dirseği bağla', f: ['asa', 'yuk', 'yat'], c: [['yuk', 'asa'], ['jab', 'dir', 'asa'], ['duz', 'asa'], ['yat', 'kro', 'asa']], t: 'Dirsekler peş peşe gelir, kolunu gevşek tut.' },
  { n: 'Mesafeleri bağla', d: 'Uzak, orta, yakın', f: ['kaf', 'tep', 'duz'], c: [['tep', 'jab', 'dir', 'duz'], ['jab', 'low', 'dir', 'yat'], ['geri', 'gvt', 'dir'], ['jab', 'dir', 'kaf'], ['blo', 'dir', 'kro', 'low']], t: 'Uzakta tekme, ortada yumruk, yakında diz ve dirsek.' },
  { n: 'Sekiz silah', d: 'Hepsi bir arada', f: ['gvt', 'yat', 'cap'], c: [['jab', 'dir', 'kro', 'low'], ['tep', 'gvt', 'dir', 'duz'], ['sli', 'dir', 'kro', 'yat'], ['blo', 'swi', 'dir', 'yat'], ['jab', 'gov', 'kro', 'duz', 'asa'], ['par', 'dir', 'low', 'kaf']], t: 'Artık düşünme, aksın. Bu haftayı istediğin kadar tekrarla.' }
];
const SAFE = [['jab', 'dir'], ['jab', 'dir', 'kro'], ['jab', 'apa', 'kro'], ['sli', 'dir'], ['jab', 'gov', 'kro']];
const CUES = ['Gardını kontrol et', 'Ayaklarını kullan', 'Nefes ver', 'Çeneni indir', 'Önce jab', 'Açıyı değiştir', 'Omuzları gevşet', 'Vur ve çık', 'Gövdeye de vur', 'Rakibi hayal et'];

// birden çok tekniği tek animasyona bağla
function combo(ids, sp = 1) {
  return { id: 'c-' + ids.join('-'), n: ids.map(i => TX[i].n).join(', '), eq: 'bw', p: [...new Set(ids.flatMap(i => TX[i].p))], s: [], m: { seq: ids, sp, rest: .6 }, yaw: .8 };
}

// A4 kâğıdı çalışmaları
const PP = /*PP*/{"jab": [0.01, 1.4, 0.98], "dir": [0.01, 1.36, 1.06], "tep": [-0.21, 1.13, 0.93], "yat": [0.01, 1.32, 0.64], "sli": [0, 1.62, 0.62]}/*PP*/;
const A4 = [
  { id: 'k-dok', n: 'Dokun ve çek', d: 'Jab, 3 × 20', yaw: 1.05, p: ['omuz', 'triceps'], m: { seq: ['jab'], sp: 1.25, rest: .8, x: { glove: 0, paper: PP.jab } }, how: ['Kâğıdı çene hizasında as, kolun tam açılınca parmak eklemlerin ancak değsin.', 'Amaç yırtmak değil: kâğıt "çıt" desin ve az sallansın.', 'Elin gittiğinden hızlı dönsün.'], g: 'Kâğıt çok savruluyorsa itiyorsun. Çok az sallanıyorsa kısa kalıyorsun.' },
  { id: 'k-dir', n: 'Direkt isabeti', d: 'Sağ direkt, 3 × 15', yaw: -1, p: ['omuz', 'gogus', 'kalca'], m: { seq: ['dir'], sp: 1.25, rest: .8, x: { glove: 0, paper: PP.dir } }, how: ['Kâğıdın ortasına kalemle küçük bir nokta koy.', 'Topuğunu çevirerek noktaya vur.', 'Her vuruştan sonra gardını tamamla, sonra tekrar.'], g: 'Nokta yerine kenara geliyorsa dirseğin dışa açılıyor.' },
  { id: 'k-kac', n: 'Sallanan kâğıttan kaç', d: 'Kafa kaçırma, 3 × 1 dakika', yaw: .6, p: ['karin', 'onbacak'], m: { seq: ['sli'], sp: 1.25, rest: .8, x: { glove: 0, paper: PP.sli, sway: 1 } }, how: ['Kâğıda hafifçe vurup sallandır.', 'Sana gelirken başını bir kafa genişliği kenara al.', 'Kâğıt geri giderken jabla karşılık ver.'], g: 'Gözünü kâğıttan ayırma, kırpma.' },
  { id: 'k-tep', n: 'Teep freni', d: 'Ön teep, 3 × 12', yaw: 1.2, p: ['onbacak', 'karin'], m: { seq: ['tep'], sp: 1.25, rest: .8, x: { glove: 0, paper: PP.tep } }, how: ['Kâğıdı göbek hizasına indir.', 'Ayak ucunun altıyla dokun ve bacağını orada yarım saniye tut.', 'Aynı yoldan geri çek.'], g: 'Dokunduktan sonra öne düşüyorsan kalçan geç kalıyor.' },
  { id: 'k-yat', n: 'Dirsekle sıyır', d: 'Yatay dirsek, 3 × 12', yaw: -.5, p: ['omuz', 'gogus'], m: { seq: ['yat'], sp: 1.25, rest: .8, x: { glove: 0, paper: PP.yat } }, how: ['Kâğıda iyice yaklaş, kolun bükükken dirseğin değsin.', 'Ucuyla sıyırıp geç, kâğıt dönsün.', 'Diğer elin yanağında.'], g: 'Kâğıt ileri gidiyorsa itiyorsun. Yana dönüyorsa kesiyorsun, doğrusu bu.' },
  { id: 'k-rit', n: 'Ritim: bir, iki, bir', d: 'Jab, direkt, jab, 3 × 10', yaw: .9, p: ['omuz', 'gogus', 'triceps'], m: { seq: ['jab', 'dir', 'jab'], sp: 1.1, rest: .8, x: { glove: 0, paper: PP.jab } }, how: ['Üç vuruşun üçü de kâğıda değsin.', 'İlki yavaş, ikincisi sert, üçüncüsü hızlı.', 'Ses eşit aralıklı gelince hızlan.'], g: 'Üçüncü vuruşta sağ elin düşer, yanağına yapıştır.' }
];
A4.forEach(a => { a.eq = 'bw'; a.s = []; a.th = 1; });
const KX = Object.fromEntries(A4.map(a => [a.id, a]));
const LK = id => X[id] || TX[id] || KX[id];

/* ---------- hocaların videoları: [video, başla, bitir (0 = sonuna kadar), ad, dik mi] ---------- */
const VS = 'Sean Fagan', VB = 'Kru Bird', FG = '640rsP_0WgY', EL = 'mp771sLeuQs';
const VID = {
  gar: [[FG, 123, 146, VS], ['sklsNPxGSs0', 0, 0, VB]],
  adm: [[FG, 154, 178, VS], [FG, 139, 185, VS + ', uzun']],
  jab: [[FG, 240, 256, VS], ['pvS7R1HfArk', 0, 0, VB], [FG, 185, 256, 'Anlatımı']],
  dir: [[FG, 332, 345, VS], ['opkRmwKD4nk', 0, 0, VB + ', jab direkt'], [FG, 259, 345, 'Anlatımı']],
  kro: [[FG, 400, 408, VS], ['HTts3Kk91ew', 0, 0, VB + ', 1-2 kroşe'], [FG, 352, 408, 'Anlatımı']],
  apa: [['f2aZLEbujCQ', 0, 0, 'Oliver Betts', 1], ['_PyWqJAlndc', 0, 0, VB + ', 1-2 aparkat']],
  gov: [['WxB0__lG5cQ', 0, 0, 'Oliver Betts', 1], ['EOO2uAmwLpE', 0, 0, 'Liam Harrison']],
  tep: [[FG, 633, 648, VS], ['Gw_Gf9jRvTM', 0, 0, VB], [FG, 573, 648, 'Anlatımı']],
  low: [['sc3PZynPie8', 0, 0, 'NightmareTV', 1], ['A6oEzBYaVoo', 0, 0, 'Sam-A'], ['jgp_vzLIX5c', 0, 0, 'Damien Trainor', 1]],
  gvt: [[FG, 536, 548, VS], ['S2I5O92wXpI', 0, 0, VB], [FG, 413, 548, 'Anlatımı']],
  swi: [['eAu89AksN7I', 0, 0, 'Damien Trainor', 1], ['-iKFiHNpOGw', 0, 0, VB], ['saN1yQqFdx8', 0, 0, 'Liam Harrison']],
  kaf: [['ry6ZC7rC6SM', 0, 0, VB], ['T0iRPgZlQBA', 0, 0, VB + ', sol']],
  duz: [[FG, 793, 804, VS], ['XzXUM6i9Qdw', 0, 0, VB], [FG, 662, 804, 'Anlatımı']],
  cap: [['iGlyEbd54D4', 40, 93, 'Delp, yavaş çekim'], ['iGlyEbd54D4', 93, 118, 'Delp, hızlı'], ['iGlyEbd54D4', 8, 40, 'Anlatımı']],
  yat: [[FG, 884, 907, VS], [EL, 92, 129, 'MMA Atlas'], ['fdsiCeQjHUo', 0, 0, VB + ', dirsekler']],
  yuk: [[EL, 43, 60, 'MMA Atlas'], ['fdsiCeQjHUo', 0, 0, VB + ', dirsekler'], [EL, 25, 85, 'Anlatımı']],
  asa: [[EL, 161, 178, 'MMA Atlas, 45 derece'], [EL, 136, 178, 'Anlatımı'], ['fdsiCeQjHUo', 0, 0, VB + ', dirsekler']],
  blo: [[FG, 1018, 1038, VS], ['zFf1grygwhE', 0, 0, VB], [FG, 956, 1065, 'Anlatımı']],
  sli: [['Nvxy_awRTQg', 0, 0, 'RobertLS', 1], ['fqB_szSOQBk', 182, 244, 'Joe Boobyer']],
  geri: [['QjYXyjY7OQY', 0, 0, 'World Fitness', 1], ['YD9pekdwezs', 0, 0, VB]],
  par: [['ETSMHkY7EmQ', 0, 0, 'Austin Liu', 1], ['fqB_szSOQBk', 0, 64, 'Joe Boobyer']]
};
