// Static ISO-3166 alpha-2 -> Turkish country names (display data only, spec 2.3). Unknown codes show the code.
const NAMES = {
  AE: 'Birleşik Arap Emirlikleri', AF: 'Afganistan', AL: 'Arnavutluk', AM: 'Ermenistan', AO: 'Angola', AR: 'Arjantin',
  AT: 'Avusturya', AU: 'Avustralya', AZ: 'Azerbaycan', BA: 'Bosna-Hersek', BD: 'Bangladeş', BE: 'Belçika',
  BG: 'Bulgaristan', BH: 'Bahreyn', BR: 'Brezilya', BY: 'Belarus', CA: 'Kanada', CH: 'İsviçre', CL: 'Şili',
  CN: 'Çin', CO: 'Kolombiya', CY: 'Kıbrıs', CZ: 'Çekya', DE: 'Almanya', DK: 'Danimarka', DZ: 'Cezayir',
  EC: 'Ekvador', EE: 'Estonya', EG: 'Mısır', ES: 'İspanya', ET: 'Etiyopya', FI: 'Finlandiya', FR: 'Fransa',
  GB: 'Birleşik Krallık', GE: 'Gürcistan', GH: 'Gana', GR: 'Yunanistan', HR: 'Hırvatistan', HU: 'Macaristan',
  ID: 'Endonezya', IE: 'İrlanda', IL: 'İsrail', IN: 'Hindistan', IQ: 'Irak', IR: 'İran', IS: 'İzlanda',
  IT: 'İtalya', JO: 'Ürdün', JP: 'Japonya', KE: 'Kenya', KG: 'Kırgızistan', KR: 'Güney Kore', KW: 'Kuveyt',
  KZ: 'Kazakistan', LB: 'Lübnan', LT: 'Litvanya', LU: 'Lüksemburg', LV: 'Letonya', LY: 'Libya', MA: 'Fas',
  MD: 'Moldova', ME: 'Karadağ', MK: 'Kuzey Makedonya', MT: 'Malta', MX: 'Meksika', MY: 'Malezya', NG: 'Nijerya',
  NL: 'Hollanda', NO: 'Norveç', NZ: 'Yeni Zelanda', OM: 'Umman', PE: 'Peru', PK: 'Pakistan', PL: 'Polonya',
  PS: 'Filistin', PT: 'Portekiz', QA: 'Katar', RO: 'Romanya', RS: 'Sırbistan', RU: 'Rusya', SA: 'Suudi Arabistan',
  SD: 'Sudan', SE: 'İsveç', SG: 'Singapur', SI: 'Slovenya', SK: 'Slovakya', SN: 'Senegal', SY: 'Suriye',
  TH: 'Tayland', TM: 'Türkmenistan', TN: 'Tunus', TR: 'Türkiye', TW: 'Tayvan', TZ: 'Tanzanya', UA: 'Ukrayna',
  US: 'Amerika Birleşik Devletleri', UZ: 'Özbekistan', VN: 'Vietnam', XK: 'Kosova', YE: 'Yemen', ZA: 'Güney Afrika',
};

export function countryName(code) {
  if (!code) return '';
  return NAMES[String(code).toUpperCase()] || code;
}

/** [{code, name}] sorted by Turkish name, for selects. */
export const COUNTRY_OPTIONS = Object.entries(NAMES)
  .map(([code, name]) => ({ code, name }))
  .sort((a, b) => a.name.localeCompare(b.name, 'tr'));
