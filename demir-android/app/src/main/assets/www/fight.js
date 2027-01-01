// Muay Thai: sağlak duruş, sol ayak önde, rakip +z yönünde. '2' ekli alanlar sağ taraftır (x dışa doğru artı).
const GD = { a: 6, yw: -35, tw: 0, rl: 0, px: 0, hy: 0, p: [.9, 0], lift: 1, fist: 1, glove: 1, f: [.1, .08, .24], f2: [.16, .11, -.25], kp: [.1, 0, 1], kp2: [.5, 0, 1], td: [-.1, 0, 1], td2: [.6, -.12, .8],
  H: [.11, 1.43, .31], H2: [.1, 1.42, .19], ep: [.35, -1, .1], ep2: [.5, -1, -.1], thumb: [0, 0, -1], thumb2: [0, .1, -1], l: 'Gard', d: .5, hold: .45 };
const PU = [-1, .05, 0];
const FT = [
  { id: 'gar', n: 'Duruş ve gard', th: 'Jot muay', g: 'Temel', say: 'gard', yaw: .75, p: [], s: ['omuz', 'onbacak', 'baldir'],
    m: [{ ...GD, l: 'Gevşek dur' }, { p: [.87, .015], H: [.11, 1.4, .31], H2: [.1, 1.39, .19], l: 'Dizler yumuşak' }],
    how: ['Sol ayak önde, sağ ayak omuz genişliğinde arkada, ucu 45 derece dışa.', 'Arka topuk yerden bir kâğıt kalınlığı kalksın.', 'Eller kaş hizasında, dirsekler kaburgayı kapatsın.', 'Çene aşağıda, omuzlar gevşek, nefes al.'],
    gap: 'Yorulunca eller iner. Her kombinasyon gardda biter, bunu alışkanlık yap.', nx: 'Adımlama' },
  { id: 'adm', n: 'Adımlama', th: 'Yang', g: 'Temel', say: 'adım at', yaw: 1.1, p: ['baldir'], s: ['onbacak'],
    m: [{ ...GD, l: 'Gard' }, { f: [.1, .13, .42], td: [-.1, .1, 1], p: [.9, .08], l: 'Ön ayak ileri', d: .3, hold: .02 }, { f: [.1, .08, .46], p: [.89, .2], f2: [.16, .14, -.1], l: 'Arka ayak takip etsin', d: .3, hold: .3 }, { f: [.1, .08, .46], f2: [.16, .11, -.25], p: [.9, .08], l: 'Arka ayak geri', d: .3, hold: .02 }],
    how: ['İleri giderken önce ön ayak, geri giderken önce arka ayak.', 'Ayaklar birbirine yaklaşmasın, çapraz olmasın.', 'Zıplama, kay. Kafan hep aynı yükseklikte.'],
    gap: 'Ayaklar yan yana gelirse dengen biter, o anda teep yersin.', nx: 'Jab' },

  { id: 'jab', n: 'Jab', th: 'Mat trong', g: 'Yumruk', say: 'ceb', yaw: 1.05, p: ['omuz', 'triceps'], s: ['gogus'],
    m: [{ ...GD, l: 'Gard', d: .28 }, { yw: -42, tw: -14, p: [.89, .07], H: [.02, 1.39, .74], ep: [.3, -1, 0], thumb: PU, l: 'Vur', d: .2, hold: .12 }],
    how: ['Sol elini dümdüz çıkar, son anda yumruğu çevir.', 'Omzun çeneni kapatsın.', 'Sağ el yanağında kalsın.', 'Çıktığı hızda aynı yoldan geri gelsin.'],
    gap: 'Sol el aşağıdan dönerse sağ direkt yersin.', nx: 'Direkt ya da low kick' },
  { id: 'dir', n: 'Direkt (sağ düz)', th: 'Mat dtrong', g: 'Yumruk', say: 'direkt', yaw: -1.0, p: ['omuz', 'gogus', 'triceps'], s: ['kalca', 'karin'],
    m: [{ ...GD, l: 'Gard', d: .32 }, { a: 10, yw: 12, tw: 30, p: [.87, .1], H: [.12, 1.43, .27], H2: [.03, 1.39, .84], ep2: [.3, -1, 0], thumb2: PU, f2: [.15, .15, -.24], td2: [.1, -.6, .9], kp2: [.15, 0, 1], l: 'Vur', d: .24, hold: .14 }],
    how: ['Güç arka ayaktan gelir: topuğu dışa çevir.', 'Kalça, omuz, yumruk sırayla döner.', 'Sol el yüzüne geri gelsin.', 'Ağırlığın öne geçsin ama burnun ön dizini geçmesin.'],
    gap: 'Öne düşersen diz ve dirsek yersin. Vurup geri otur.', nx: 'Sol kroşe ya da sol diz' },
  { id: 'kro', n: 'Sol kroşe', th: 'Mat wiang', g: 'Yumruk', say: 'kroşe', yaw: .55, p: ['gogus', 'omuz'], s: ['karin', 'kalca'],
    m: [{ ...GD, l: 'Gard', d: .32 }, { yw: -48, tw: -12, H: [.24, 1.46, .28], ep: [1, -.2, .1], l: 'Hafif yüklen', d: .25, hold: .02 }, { yw: 0, tw: 6, p: [.89, .04], H: [.03, 1.42, .47], ep: [1, .15, .1], thumb: [0, 1, -.2], td: [-.7, 0, .7], f: [.1, .11, .24], l: 'Kroşe', d: .2, hold: .14 }],
    how: ['Dirsek 90 derece ve yumrukla aynı yükseklikte.', 'Ön ayağın ucunda içe dön.', 'Kolunla değil gövdenle savur.', 'Hedefi geçince dur, savrulma.'],
    gap: 'Açılırken yüzün boşta. Önce bir düz yumrukla kapat, sonra kroşe.', nx: 'Sağ low kick' },
  { id: 'apa', n: 'Sağ aparkat', th: 'Mat seuy', g: 'Yumruk', say: 'aparkat', yaw: -.85, p: ['biceps', 'omuz'], s: ['kalca', 'karin', 'onbacak'],
    m: [{ ...GD, l: 'Gard', d: .32 }, { a: 12, yw: -40, tw: 0, rl: -6, p: [.84, 0], H2: [.14, 1.2, .1], ep2: [.3, -.8, -.6], l: 'Dizden yüklen', d: .28, hold: .03 }, { a: 2, yw: 8, tw: 22, rl: 0, p: [.91, .07], H2: [.02, 1.42, .42], ep2: [.1, -1, .2], thumb2: [1, 0, -.2], f2: [.15, .15, -.24], td2: [.15, -.6, .9], l: 'Aparkat', d: .2, hold: .14 }],
    how: ['Dizini kır, omzunu düşür.', 'Bacaktan yukarı it, avuç sana baksın.', 'Kısa mesafede, çeneye ve karına.', 'Sol el yanağında.'],
    gap: 'Eli bel hizasına düşürme, karşıdan kroşe gelir.', nx: 'Sol kroşe' },
  { id: 'gov', n: 'Gövdeye sol kroşe', th: 'Mat lam tua', g: 'Yumruk', say: 'gövde', yaw: .7, p: ['gogus', 'omuz'], s: ['karin', 'onbacak'],
    m: [{ ...GD, l: 'Gard', d: .34 }, { a: 14, yw: -42, rl: 10, p: [.8, .02], px: .05, H: [.26, 1.14, .24], ep: [.8, -.6, -.3], l: 'Dizden alçal', d: .28, hold: .03 }, { a: 14, yw: 0, tw: 6, rl: 6, p: [.8, .06], px: .04, H: [.08, 1.1, .5], ep: [1, -.35, .1], thumb: [0, 1, 0], l: 'Karaciğer', d: .2, hold: .14 }],
    how: ['Belden değil dizden alçal.', 'Hedef rakibin sağ kaburgasının altı.', 'Gözün hep yukarıda.', 'Sağ el şakağında.'],
    gap: 'Başın öne düşerse diz yersin.', nx: 'Yukarı sol kroşe' },

  { id: 'tep', n: 'Ön teep', th: 'Teep', g: 'Tekme', say: 'tip', yaw: 1.2, p: ['onbacak', 'karin'], s: ['kalca'],
    m: [{ ...GD, l: 'Gard', d: .4 }, { a: -2, yw: -25, p: [.92, -.1], f: [.06, .72, .26], kp: [.05, 1, .5], td: [0, .3, 1], f2: [.14, .09, -.2], l: 'Dizi göğsüne çek', d: .3, hold: .02 }, { a: -16, yw: -12, p: [.93, -.02], f: [-.02, 1.06, .84], td: [0, 1, .3], kp: [0, 1, .2], f2: [.14, .1, -.2], H: [.15, 1.38, .18], H2: [.1, 1.42, .1], l: 'Kalçayla it', d: .22, hold: .16 }, { a: -2, yw: -25, p: [.92, -.08], f: [.06, .72, .26], kp: [.05, 1, .5], td: [0, .3, 1], l: 'Geri çek', d: .26, hold: 0 }],
    how: ['Önce diz yukarı, sonra kalçayı ileri it.', 'Ayak ucunun altıyla (topuk değil) göbeğe bas.', 'Destek ayağının ucunda hafif yüksel.', 'Bacağı aynı yoldan geri çek, öne düşme.'],
    gap: 'Ayağını geç çekersen tutulur.', nx: 'Direkt ya da sağ gövde tekmesi' },
  { id: 'low', n: 'Sağ low kick', th: 'Tae kha', g: 'Tekme', say: 'lov kik', yaw: -.55, p: ['kalca', 'onbacak'], s: ['karin', 'baldir'],
    m: [{ ...GD, l: 'Gard', d: .5 }, { yw: 5, tw: -10, p: [.89, .05], px: .03, f: [.18, .09, .26], td: [.7, 0, .7], f2: [.24, .4, -.12], kp2: [.7, .1, .8], td2: [.1, -.8, -.3], l: 'Ayağı dışa aç', d: .3, hold: .02 }, { a: 2, yw: 72, tw: -8, rl: 14, p: [.88, .1], px: .03, f: [.18, .1, .26], td: [1, 0, 0], f2: [-.1, .5, .84], kp2: [-1, .45, .2], td2: [-.5, -.45, .8], H: [.12, 1.42, .28], H2: [.34, 1.12, -.12], ep2: [.8, -.6, -.5], l: 'Kaval kemiğiyle', d: .22, hold: .14 }, { yw: 15, tw: 0, p: [.89, .03], f: [.16, .09, .26], f2: [.24, .36, -.1], kp2: [.6, .1, .8], td2: [.2, -.8, -.2], td: [.7, 0, .7], l: 'Geri çek', d: .3, hold: 0 }],
    how: ['Ön ayağı 45 derece dışa bas, kalça yolu açılsın.', 'Ayakla değil kaval kemiğinin altıyla vur.', 'Kalçayı çevir, bacağı savur.', 'Hedef dizin bir karış üstü, hafif aşağı doğru.'],
    gap: 'Önünde yumruk yoksa kolay bloklanır. Jab ya da direktle gözünü kapat.', nx: 'Direkt, sol kroşe' },
  { id: 'gvt', n: 'Sağ gövde tekmesi', th: 'Tae tat', g: 'Tekme', say: 'sağ tekme', yaw: -.55, p: ['kalca', 'onbacak'], s: ['karin', 'baldir', 'sirt'],
    m: [{ ...GD, l: 'Gard', d: .55 }, { yw: 10, tw: -10, p: [.91, .05], px: .04, f: [.2, .1, .22], td: [.7, 0, .7], f2: [.22, .55, .0], kp2: [.5, .6, .8], td2: [.1, -.9, -.2], l: 'Dışa adım, diz yukarı', d: .32, hold: .02 }, { a: 0, yw: 84, tw: -10, rl: 30, p: [.95, .08], px: .05, f: [.19, .12, .22], td: [.95, 0, -.3], f2: [-.06, 1.08, .88], kp2: [-1, .5, .1], td2: [-.3, -.1, 1], H: [.12, 1.4, .24], H2: [.4, 1.1, -.2], ep2: [.9, -.5, -.4], l: 'Kalçayı çevir', d: .24, hold: .16 }, { yw: 15, tw: 0, rl: 4, p: [.9, .02], f2: [.22, .5, -.02], kp2: [.5, .6, .8], td2: [.1, -.9, -.2], f: [.16, .09, .24], td: [.5, 0, .8], l: 'Gardına dön', d: .32, hold: 0 }],
    how: ['Sol ayakla dışa küçük bir adım at.', 'Parmak ucunda yüksel, topuğun hedefe baksın.', 'Sağ kol aşağı savrulur, sol el yüzde.', 'Kaval kemiğiyle kaburgaya ya da kola vur.'],
    gap: 'Destek ayağın dönmezse güç çıkmaz, dizini de yorar.', nx: 'Aynı tekme tekrar ya da direkt' },
  { id: 'swi', n: 'Switch kick (sol)', th: 'Tae sub', g: 'Tekme', say: 'sviç kik', yaw: .6, p: ['kalca', 'onbacak'], s: ['karin', 'baldir'],
    m: [{ ...GD, l: 'Gard', d: .5 }, { yw: 30, p: [.88, 0], f: [.14, .11, -.24], f2: [.12, .08, .22], td: [.6, -.12, .8], td2: [.5, 0, .9], kp: [.5, 0, 1], kp2: [.2, 0, 1], l: 'Ayakları değiştir', d: .24, hold: .02 }, { yw: -5, tw: 8, p: [.91, .05], px: -.04, f: [.22, .55, .02], kp: [.5, .6, .8], td: [.1, -.9, -.2], f2: [.18, .1, .22], td2: [.8, 0, .6], l: 'Diz yukarı', d: .24, hold: 0 }, { a: 0, yw: -84, tw: 10, rl: -30, p: [.95, .08], px: -.05, f: [-.06, 1.08, .88], kp: [-1, .5, .1], td: [-.3, -.1, 1], f2: [.19, .12, .22], td2: [.95, 0, -.3], H: [.4, 1.1, -.2], ep: [.9, -.5, -.4], H2: [.12, 1.4, .24], l: 'Sol tekme', d: .22, hold: .16 }, { yw: -20, rl: 0, tw: 0, px: 0, p: [.9, .02], f: [.15, .5, .1], kp: [.4, .6, .8], td: [.1, -.8, .2], f2: [.16, .1, -.05], td2: [.6, 0, .8], l: 'Gardına dön', d: .32, hold: 0 }],
    how: ['Ayakları yerinde hızlıca değiştir, zıplama yüksek olmasın.', 'Yeni arkadaki sol bacakla hemen vur.', 'Sol kol aşağı savrulur, sağ el yüzde.', 'Değişim ve tekme tek hareket gibi olsun.'],
    gap: 'Değişimi belli edersen direkt yersin. Jabın arkasına sakla.', nx: 'Direkt' },
  { id: 'kaf', n: 'Kafa tekmesi', th: 'Tae kan kor', g: 'Tekme', say: 'yüksek tekme', yaw: -.55, p: ['kalca', 'onbacak'], s: ['karin', 'sirt', 'baldir'],
    m: [{ ...GD, l: 'Gard', d: .55 }, { yw: 12, tw: -10, p: [.91, .03], px: .05, f: [.21, .1, .2], td: [.7, 0, .7], f2: [.2, .62, .02], kp2: [.4, .8, .8], td2: [.1, -.9, -.1], l: 'Diz yukarı', d: .32, hold: .02 }, { a: -4, yw: 88, tw: -8, rl: 46, p: [.97, .05], px: .06, f: [.19, .13, .2], td: [.9, 0, -.45], f2: [-.06, 1.5, .76], kp2: [-1, .5, 0], td2: [-.3, .2, 1], H: [.12, 1.32, .16], H2: [.42, 1.06, -.28], ep2: [.9, -.5, -.4], l: 'Boyuna', d: .26, hold: .16 }, { yw: 15, tw: 0, rl: 4, p: [.9, .02], f2: [.22, .5, -.02], kp2: [.5, .6, .8], td2: [.1, -.9, -.2], f: [.16, .09, .24], td: [.5, 0, .8], l: 'Gardına dön', d: .36, hold: 0 }],
    how: ['Gövde tekmesiyle aynı başlar, rakip ayırt edemez.', 'Yüksekliği esneklik verir, zorlama.', 'Önce bel hizasında kusursuz yap, sonra haftalar içinde yükselt.'],
    gap: 'Isınmadan deneme, kasık çekmesi yaparsın.', nx: 'Gard ve geri adım' },

  { id: 'duz', n: 'Sağ düz diz', th: 'Khao trong', g: 'Diz', say: 'diz', yaw: -1.1, p: ['kalca', 'onbacak', 'karin'], s: ['sirt'],
    m: [{ ...GD, l: 'Gard', d: .45 }, { a: 4, yw: -25, H: [.1, 1.56, .5], H2: [.08, 1.56, .46], thumb: [0, 0, -1], thumb2: [0, 0, -1], l: 'Başını tut', d: .28, hold: .08 }, { a: -18, yw: 10, tw: -6, p: [.95, .16], f: [.1, .1, .2], f2: [.08, .74, .2], kp2: [.05, 1, 1], td2: [0, -1, .1], H: [.12, 1.3, .32], H2: [.1, 1.3, .3], l: 'Kalçayı ileri it', d: .22, hold: .16 }],
    how: ['Başı aşağı ve kendine çek.', 'Diz yukarı değil ileri gider, mızrak gibi.', 'Parmak ucunda yüksel, kalçayı it.', 'Ayak ucunu aşağı uzat.'],
    gap: 'Kalçan geride kalırsa itilir ve düşersin.', nx: 'Sol diz ya da dirsek' },
  { id: 'cap', n: 'Çapraz diz', th: 'Khao chiang', g: 'Diz', say: 'çapraz diz', yaw: -.5, p: ['kalca', 'karin'], s: ['onbacak'],
    m: [{ ...GD, H: [.1, 1.56, .5], H2: [.08, 1.56, .46], yw: -20, l: 'Clinch', d: .4 }, { yw: -30, rl: 8, p: [.92, .04], f2: [.34, .5, -.1], kp2: [1, .5, .5], td2: [.2, -.9, -.1], f: [.1, .09, .22], l: 'Dizi yana aç', d: .28, hold: .02 }, { a: -8, yw: 40, rl: 12, p: [.94, .12], f2: [.1, .78, .12], kp2: [-.3, .7, 1], td2: [.4, -.9, -.1], f: [.1, .1, .22], td: [.5, 0, .8], H: [.06, 1.44, .42], H2: [.12, 1.4, .38], l: 'Kaburgaya çevir', d: .22, hold: .16 }],
    how: ['Dizi yandan aç, içe çevirerek kaburgaya sok.', 'Kalça diziyle birlikte dönsün.', 'Clinch içinde kısa mesafe silahı.'],
    gap: 'Dizi açarken dengen tek ayakta, rakibi bırakma.', nx: 'Diğer diz' },
  { id: 'ucd', n: 'Sıçramalı diz', th: 'Khao loi', g: 'Diz', say: 'uçan diz', yaw: -1.1, p: ['kalca', 'onbacak', 'baldir'], s: ['karin'], loud: 1,
    m: [{ ...GD, l: 'Gard', d: .5 }, { a: 14, yw: -20, p: [.78, .02], l: 'Yaylan', d: .3, hold: .03 }, { a: -14, yw: 10, p: [1.16, .24], f: [.12, .36, .02], td: [0, -.9, .2], kp: [.1, 0, 1], f2: [.08, .96, .26], kp2: [.05, 1, 1], td2: [0, -1, .1], H: [.12, 1.6, .42], H2: [.12, 1.52, .36], l: 'Sıçra ve sok', d: .26, hold: .14 }, { a: 10, yw: -20, p: [.84, .06], l: 'Yumuşak in', d: .26, hold: .04 }],
    how: ['Arka diz havaya, ön ayakla sıçra.', 'Yukarıdan çok ileri git.', 'Dizler bükük, sessiz in.'],
    gap: 'Boşa giderse tamamen açıkta kalırsın. Rakip gerilerken kullan.', nx: 'İnerken dirsek' },

  { id: 'yat', n: 'Yatay dirsek (sağ)', th: 'Sok tat', g: 'Dirsek', say: 'dirsek', yaw: -.5, p: ['omuz', 'gogus'], s: ['karin', 'kalca'],
    m: [{ ...GD, l: 'Gard', d: .36 }, { yw: -38, H2: [.16, 1.46, .1], ep2: [1, .0, -.2], l: 'Dirseği kaldır', d: .22, hold: .02 }, { a: 8, yw: 22, tw: 30, p: [.89, .1], H2: [-.1, 1.5, .24], ep2: [-.1, .1, 1], thumb2: [-.6, -.4, 0], f2: [.15, .15, -.24], td2: [.15, -.6, .9], l: 'Kesici savur', d: .2, hold: .15 }],
    how: ['El açık ve gevşek, göğsüne yakın.', 'Dirsek ucuyla, bıçak gibi yatay kes.', 'Kalça ve omuz birlikte döner.', 'Ancak çok yakınken: yumruk mesafesinin yarısı.'],
    gap: 'Uzaktan deneme, boşa gider ve kroşe yersin.', nx: 'Sol diz ya da ters dirsek' },
  { id: 'yuk', n: 'Yukarı dirsek (sağ)', th: 'Sok ngat', g: 'Dirsek', say: 'yukarı dirsek', yaw: -1.0, p: ['omuz'], s: ['onbacak', 'kalca', 'karin'],
    m: [{ ...GD, l: 'Gard', d: .36 }, { a: 10, yw: -30, p: [.85, .02], H2: [.08, 1.4, .1], ep2: [.1, -1, .2], l: 'Dizden yüklen', d: .24, hold: .02 }, { a: -2, yw: 8, tw: 22, p: [.92, .1], H2: [.14, 1.62, .1], ep2: [-.1, .55, 1], thumb2: [-1, 0, 0], f2: [.15, .15, -.24], td2: [.15, -.6, .9], l: 'Çeneye yukarı', d: .2, hold: .15 }],
    how: ['Elini kulağının yanından geçir.', 'Dirsek gardın arasından dümdüz yukarı.', 'Bacaklarla it.'],
    gap: 'Diğer elin yüzünden ayrılmasın.', nx: 'Aşağı dirsek' },
  { id: 'asa', n: 'Aşağı dirsek (sağ)', th: 'Sok sap', g: 'Dirsek', say: 'aşağı dirsek', yaw: -.7, p: ['omuz', 'sirt'], s: ['karin'],
    m: [{ ...GD, l: 'Gard', d: .36 }, { a: 0, yw: -25, p: [.93, .04], H2: [.16, 1.66, .06], ep2: [.35, 1, .5], f2: [.15, .15, -.24], td2: [.2, -.5, .9], l: 'Yukarı al', d: .26, hold: .04 }, { a: 14, yw: 14, tw: 24, p: [.86, .1], H2: [-.06, 1.36, .24], ep2: [.05, -.2, 1], l: 'Çapraz in', d: .2, hold: .15 }],
    how: ['Dirseği başının üstüne kaldır.', 'Yukarıdan aşağı çapraz indir.', 'Dizini kırıp ağırlığını kat.'],
    gap: 'Kol yukarıdayken kaburgan açık, hızlı ol.', nx: 'Diz' },
  { id: 'don', n: 'Dönerek dirsek', th: 'Sok klap', g: 'Dirsek', say: 'döner dirsek', yaw: .9, p: ['omuz', 'sirt'], s: ['kalca', 'karin'], loud: 1,
    m: [{ ...GD, l: 'Gard', d: .02 }, { yw: -85, hy: -20, p: [.89, .06], f: [-.1, .08, .3], td: [-.9, 0, .5], kp: [-.6, 0, .8], l: 'Sol ayağı çapraz bas', d: .34, hold: .02 }, { yw: -165, tw: -10, hy: -215, p: [.9, .1], f: [-.1, .09, .28], td: [-.5, 0, -.9], kp: [-.3, 0, -1], f2: [.1, .13, .02], td2: [.3, 0, -1], kp2: [.26, 0, -1], H2: [-.02, 1.42, -.1], ep2: [.8, -.2, .6], H: [-.02, 1.42, -.14], thumb: [0, 0, 1], thumb2: [0, 0, 1], l: 'Omzunun üstünden bak', d: .26, hold: .02 }, { yw: -222, tw: -16, hy: -330, p: [.9, .14], f: [-.08, .1, .26], td: [.5, 0, -.9], kp: [.6, 0, -.8], f2: [-.16, .09, .24], td2: [-.6, 0, -.7], kp2: [-.7, 0, -.7], H2: [-.17, 1.41, .1], ep2: [.1, .15, 1], thumb2: [-.6, .5, 0], H: [.2, 1.4, .0], ep: [.6, -1, 0], l: 'Dirsek arkadan gelir', d: .22, hold: .2 }, { ...GD, yw: -395, hy: -360, l: 'Gardına dön', d: .45, hold: .4 }],
    how: ['Sol ayağı rakibin önüne çapraz bas.', 'Sırtını dönerken başını önce çevir, hedefi gör.', 'Arkadan gelen sağ dirseği yatay savur.', 'Tam dönüp gardda bitir.'],
    gap: 'Sırtın dönük anda körsün. Jab ya da direktin arkasına sakla.', nx: 'Gard, geri adım' },

  { id: 'blo', n: 'Tekme bloğu (check)', th: 'Yok bang', g: 'Savunma', say: 'blok', yaw: .7, p: ['onbacak', 'karin'], s: ['omuz'],
    m: [{ ...GD, l: 'Gard', d: .36 }, { a: 2, yw: -25, p: [.92, -.06], f: [.2, .5, .2], kp: [.55, .8, .8], td: [.25, .25, 1], f2: [.12, .1, -.16], H: [.17, 1.4, .28], ep: [.5, -1, .3], l: 'Diz dirseğe değsin', d: .22, hold: .3 }],
    how: ['Dizini 45 derece dışa kaldır, dirseğine değsin.', 'Ayak ucunu yukarı çek, kaval kemiğin sertleşsin.', 'Gövden dik, destek bacağı hafif bükük.'],
    gap: 'Geç kalırsan uyluğun yer. Ayağı indirir indirmez cevap ver.', nx: 'Direkt ya da aynı bacakla teep' },
  { id: 'sli', n: 'Kafa kaçırma (slip)', th: 'Lop', g: 'Savunma', say: 'kaç', yaw: .25, p: ['karin'], s: ['onbacak', 'kalca'],
    m: [{ ...GD, l: 'Gard', d: .28 }, { a: 14, yw: -8, tw: 10, rl: 16, p: [.84, .03], px: .07, H: [.04, 1.36, .33], H2: [.0, 1.36, .26], l: 'Sola kaç', d: .2, hold: .1 }, { l: 'Gard', d: .26, hold: .1 }, { a: 14, yw: -48, rl: -16, p: [.84, .03], px: -.08, H: [.2, 1.36, .3], H2: [.2, 1.36, .2], l: 'Sağa kaç', d: .2, hold: .1 }],
    how: ['Başını değil gövdeni birlikte kaydır.', 'Sadece bir kafa genişliği, fazlası dengeni bozar.', 'Dizler yaylansın, gözün rakipte.'],
    gap: 'Belden öne eğilme, Muay Thai\'de diz ve tekme yersin.', nx: 'Kaçtığın taraftan yumruk' },
  { id: 'geri', n: 'Geri yaslanma', th: 'En lang', g: 'Savunma', say: 'yaslan', yaw: 1.2, p: ['karin'], s: ['onbacak', 'kalca'],
    m: [{ ...GD, l: 'Gard', d: .34 }, { a: -20, yw: -35, p: [.87, -.13], H: [.12, 1.4, .16], H2: [.1, 1.38, .0], l: 'Arka ayağa otur', d: .24, hold: .2 }],
    how: ['Ağırlığı arka ayağa al, gövdeyi geri yasla.', 'Ayakların yerinden oynamasın.', 'Tekme önünden geçer geçmez geri gel ve vur.'],
    gap: 'Yaslanıp kalırsan ikinci tekme yakalar.', nx: 'Sağ gövde tekmesi' },
  { id: 'par', n: 'El ile savma', th: 'Pat', g: 'Savunma', say: 'sav', yaw: -.4, p: ['omuz', 'onkol'], s: ['gogus'],
    m: [{ ...GD, l: 'Gard', d: .28 }, { yw: -28, H2: [-.03, 1.42, .38], ep2: [.5, -1, .1], l: 'Jabı yana it', d: .16, hold: .12 }],
    how: ['Gelen jabı sağ avucunla küçük bir hareketle yana it.', 'Elini uzatma, sana gelmesini bekle.', 'Bir karış yeter.'],
    gap: 'Uzağa uzanırsan aldatmaya düşersin.', nx: 'Hemen jab' }
];
const TH = { gar: 0, kro: 2, apa: 2, gov: 2, tep: 2, low: 2, gvt: 2, swi: 3, kaf: 2, duz: 2, cap: 2, ucd: 2, yat: 2, yuk: 2, asa: 2, don: 3 };
FT.forEach(t => { t.eq = 'bw'; t.th_ = t.th; t.th = TH[t.id] ?? 1; t.fight = 1; });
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
  { n: 'Çapraz diz', d: 'Kısa mesafe baskı', f: ['cap', 'ucd'], c: [['duz', 'cap'], ['jab', 'dir', 'cap'], ['gov', 'kro', 'duz'], ['tep', 'ucd']], t: 'Clinch\'te dik dur, kalçanı yakın tut.' },
  { n: 'Dirseğe giriş', d: 'Yatay ve yukarı dirsek', f: ['yat', 'yuk'], c: [['jab', 'dir', 'yat'], ['jab', 'yat'], ['kro', 'yuk'], ['par', 'yat'], ['yat', 'duz']], t: 'Dirsek yumruğun yarı mesafesidir. Önce yaklaş.' },
  { n: 'Ustalık dirsekleri', d: 'Aşağı ve dönerek dirsek', f: ['asa', 'don'], c: [['yuk', 'asa'], ['jab', 'dir', 'don'], ['duz', 'asa'], ['yat', 'kro', 'don']], t: 'Dönerken önce başını çevir. Odada etrafını boşalt.' },
  { n: 'Mesafeleri bağla', d: 'Uzak, orta, yakın', f: ['kaf', 'tep', 'duz'], c: [['tep', 'jab', 'dir', 'duz'], ['jab', 'low', 'dir', 'yat'], ['geri', 'gvt', 'dir'], ['jab', 'dir', 'kaf'], ['blo', 'dir', 'kro', 'low']], t: 'Uzakta tekme, ortada yumruk, yakında diz ve dirsek.' },
  { n: 'Sekiz silah', d: 'Hepsi bir arada', f: ['gvt', 'yat', 'cap'], c: [['jab', 'dir', 'kro', 'low'], ['tep', 'gvt', 'dir', 'duz'], ['sli', 'dir', 'kro', 'yat'], ['blo', 'swi', 'dir', 'don'], ['jab', 'gov', 'kro', 'duz', 'asa'], ['par', 'dir', 'low', 'kaf']], t: 'Artık düşünme, aksın. Bu haftayı istediğin kadar tekrarla.' }
];
const SAFE = [['jab', 'dir'], ['jab', 'dir', 'kro'], ['jab', 'apa', 'kro'], ['sli', 'dir'], ['jab', 'gov', 'kro']];
const CUES = ['Gardını kontrol et', 'Ayaklarını kullan', 'Nefes ver', 'Çeneni indir', 'Önce jab', 'Açıyı değiştir', 'Omuzları gevşet', 'Vur ve çık', 'Gövdeye de vur', 'Rakibi hayal et'];

// birden çok tekniği tek animasyona bağla
function combo(ids, sp = 1) {
  const m = [{ ...GD, d: .3, hold: .5, l: 'Gard' }], ms = new Set();
  ids.forEach((id, k) => {
    const t = TX[id]; t.p.forEach(x => ms.add(x));
    t.m.slice(1).forEach(fr => m.push({ ...GD, ...fr, d: (fr.d || .3) * sp, hold: (fr.hold ?? .1) * .8, l: t.n.replace(/ \(.*/, '') }));
    if (id === 'don') m.push({ ...GD, d: .01, hold: 0 });
    else if (k < ids.length - 1) m.push({ ...GD, d: .2 * sp, hold: .02, l: '' });
  });
  return { id: 'c-' + ids.join('-'), n: ids.map(i => TX[i].n).join(', '), eq: 'bw', p: [...ms], s: [], m, yaw: .8 };
}

// A4 kâğıdı çalışmaları
const pap = (id, at, swing, x = {}) => TX[id].m.map((fr, i) => ({ ...(i ? fr : { ...fr, glove: 0 }), ...(i ? {} : x), paper: at, pw: swing[i] || 0 }));
const A4 = [
  { id: 'k-dok', n: 'Dokun ve çek', d: 'Jab, 3 × 20', yaw: 1.05, p: ['omuz', 'triceps'], m: pap('jab', [.0, 1.43, .93], [0, .35]), how: ['Kâğıdı çene hizasında as, kolun tam açılınca parmak eklemlerin ancak değsin.', 'Amaç yırtmak değil: kâğıt "çıt" desin ve az sallansın.', 'Elin gittiğinden hızlı dönsün.'], g: 'Kâğıt çok savruluyorsa itiyorsun. Çok az sallanıyorsa kısa kalıyorsun.' },
  { id: 'k-dir', n: 'Direkt isabeti', d: 'Sağ direkt, 3 × 15', yaw: -1, p: ['omuz', 'gogus', 'kalca'], m: pap('dir', [-.03, 1.43, 1.03], [0, .45]), how: ['Kâğıdın ortasına kalemle küçük bir nokta koy.', 'Topuğunu çevirerek noktaya vur.', 'Her vuruştan sonra gardını tamamla, sonra tekrar.'], g: 'Nokta yerine kenara geliyorsa dirseğin dışa açılıyor.' },
  { id: 'k-kac', n: 'Sallanan kâğıttan kaç', d: 'Kafa kaçırma, 3 × 1 dakika', yaw: .6, p: ['karin', 'onbacak'], m: pap('sli', [0, 1.6, .42], [-.5, .9, -.5, .9]), how: ['Kâğıda hafifçe vurup sallandır.', 'Sana gelirken başını bir kafa genişliği kenara al.', 'Kâğıt geri giderken jabla karşılık ver.'], g: 'Gözünü kâğıttan ayırma, kırpma.' },
  { id: 'k-tep', n: 'Teep freni', d: 'Ön teep, 3 × 12', yaw: 1.2, p: ['onbacak', 'karin'], m: pap('tep', [.0, 1.1, 1.0], [0, 0, .3, 0]), how: ['Kâğıdı göbek hizasına indir.', 'Ayak ucunun altıyla dokun ve bacağını orada yarım saniye tut.', 'Aynı yoldan geri çek.'], g: 'Dokunduktan sonra öne düşüyorsan kalçan geç kalıyor.' },
  { id: 'k-yat', n: 'Dirsekle sıyır', d: 'Yatay dirsek, 3 × 12', yaw: -.5, p: ['omuz', 'gogus'], m: pap('yat', [-.02, 1.43, .5], [0, 0, .7]), how: ['Kâğıda iyice yaklaş, kolun bükükken dirseğin değsin.', 'Ucuyla sıyırıp geç, kâğıt dönsün.', 'Diğer elin yanağında.'], g: 'Kâğıt ileri gidiyorsa itiyorsun. Yana dönüyorsa kesiyorsun, doğrusu bu.' },
  { id: 'k-rit', n: 'Ritim: bir, iki, bir', d: 'Jab, direkt, jab, 3 × 10', yaw: .9, p: ['omuz', 'gogus', 'triceps'], m: (() => { const c = combo(['jab', 'dir', 'jab'], 1).m; return c.map((f, i) => ({ ...f, glove: 0, paper: [0, 1.43, .97], pw: i % 2 ? .35 : 0 })); })(), how: ['Üç vuruşun üçü de kâğıda değsin.', 'İlki yavaş, ikincisi sert, üçüncüsü hızlı.', 'Ses eşit aralıklı gelince hızlan.'], g: 'Üçüncü vuruşta sağ elin düşer, yanağına yapıştır.' }
];
A4.forEach(a => { a.eq = 'bw'; a.s = []; a.th = TH[a.id.slice(2)] ?? 1; });
const KX = Object.fromEntries(A4.map(a => [a.id, a]));
const LK = id => X[id] || TX[id] || KX[id];
