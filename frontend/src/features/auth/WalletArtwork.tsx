// Curved lines echo the engraved patterns on banknotes.
function Etching({ count, step, path }: { count: number; step: number; path: string }) {
  return Array.from({ length: count }, (_, i) => (
    <path key={i} d={path} transform={'translate(0 ' + i * step + ')'} />
  ))
}

export function WalletArtwork() {
  return (
    <div className="artwork" aria-hidden="true">
      <svg viewBox="0 0 720 1000" preserveAspectRatio="xMidYMid slice" width="100%" height="100%">
        <defs>
          <linearGradient id="sky" x2="0" y2="1">
            <stop stopColor="var(--sky)" />
            <stop offset=".54" stopColor="var(--horizon)" />
          </linearGradient>
          <linearGradient id="jade" x1="0" y1="0" x2="1" y2="1">
            <stop stopColor="#259c76" />
            <stop offset=".48" stopColor="#00634c" />
            <stop offset="1" stopColor="#013931" />
          </linearGradient>
          <linearGradient id="chip" x2="1" y2="1">
            <stop stopColor="#e6bd74" /><stop offset=".45" stopColor="#fff1bd" />
            <stop offset="1" stopColor="#c99a54" />
          </linearGradient>
          <linearGradient id="near" x2=".8" y2="1">
            <stop stopColor="#0e755c" /><stop offset="1" stopColor="#002f28" />
          </linearGradient>
          <clipPath id="card"><rect width="396" height="248" rx="22" /></clipPath>
          <filter id="grain" x="0" y="0" width="100%" height="100%">
            <feTurbulence type="fractalNoise" baseFrequency=".55" numOctaves="3" stitchTiles="stitch" />
            <feColorMatrix type="saturate" values="0" />
          </filter>
          <path id="bird" d="M-18 -5 Q-7 -7 0 3 Q4 -8 17 -10 Q7 -6 1 7 L-1 7 Q-6 -2 -18 -5" />
          <g id="dots" fill="#f1f6e5">
            <circle r="3"/><circle cx="12" r="3"/><circle cx="24" r="3"/><circle cx="36" r="3"/>
          </g>
        </defs>

        <rect width="720" height="1000" fill="url(#sky)" />
        <circle cx="500" cy="331" r="150" fill="var(--sun)" />
        <g fill="var(--bird)">
          <use href="#bird" transform="translate(191 273) rotate(9)" />
          <use href="#bird" transform="translate(242 240) scale(.71) rotate(-9)" />
          <use href="#bird" transform="translate(274 270) scale(.45)" />
        </g>

        <g className="land">
          <path fill="#a8ccac" d="M0 443 Q129 376 298 460 T720 356 V1000H0Z" />
          <path fill="#70b299" d="M0 376 C210 389 282 591 522 470 Q659 391 720 408 V1000H0Z" />
          <path fill="#38997e" d="M0 599 C241 508 304 693 537 526 Q661 435 720 446 V1000H0Z" />
          <path fill="#11765e" d="M0 445 C213 463 206 696 720 565 V1000H0Z" />
          <g stroke="#9cdfb3" strokeWidth=".9" fill="none" opacity=".45">
            <Etching count={44} step={6} path="M0 451 C213 469 206 702 720 571" />
          </g>
        </g>

        <g transform="translate(360 505) rotate(-14) translate(-198 -124)">
          <g clipPath="url(#card)">
            <rect width="396" height="248" fill="url(#jade)" />
            <g fill="none" stroke="#b7f6c7" strokeWidth=".85" opacity=".5">
              {Array.from({ length: 66 }, (_, i) => (
                <ellipse key={i} cx={387 - i * 1.5} cy="126" rx={72 + i * 1.6} ry="207"
                  transform={'rotate(' + (i * 1.45 - 76) + ' 341 126)'} />
              ))}
            </g>
            <g transform="translate(36 49)" stroke="#967f4e" strokeWidth="1.15">
              <rect width="55" height="42" rx="8" fill="url(#chip)" />
              <path fill="none" d="M15 0v8l6 6v14l-6 6v8M40 0v8l-6 6v14l6 6v8M0 14h21m13 0h21M0 28h21m13 0h21M15 8h25M15 34h25" />
            </g>
            <g fill="none" stroke="#fcf8d9" strokeWidth="2.6" strokeLinecap="round">
              <path d="M107 65q3 5 0 10m5-14q6 9 0 18m5-22q9 13 0 26m5-30q12 17 0 34" />
            </g>
            <g transform="translate(42 156)">
              <use href="#dots" /><use href="#dots" x="61"/><use href="#dots" x="122"/>
              <text x="181" y="7" fill="#fffbe9" fontFamily="monospace" fontSize="22" letterSpacing="3">4829</text>
            </g>
          </g>
          <rect width="396" height="248" rx="22" fill="none" stroke="#ebffe0" strokeOpacity=".56" strokeWidth="2" />
        </g>

        <g className="land">
          <path fill="#41a77e" d="M0 731 C342 795 493 544 720 519V1000H0Z" />
          <g fill="none" stroke="#a6dca3" opacity=".75">
            <Etching count={70} step={5.5} path="M0 736 C342 800 493 549 720 524" />
          </g>
          <path fill="url(#near)" d="M0 531 C257 508 459 885 720 721 V1000H0Z" />
          <g fill="none" stroke="#81c997" opacity=".47" strokeWidth="1.1">
            <Etching count={73} step={7} path="M0 537 C257 514 459 891 720 727" />
          </g>
          <path fill="url(#near)" d="M0 900 C344 986 483 613 720 638 V1000H0Z" />
          <g fill="none" stroke="#70ba88" opacity=".52" strokeWidth="1.2">
            <Etching count={52} step={8} path="M0 908 C344 994 483 621 720 646" />
          </g>
          <path fill="#003f34" d="M0 756 Q127 702 331 860T720 950V1000H0Z" />
          <g fill="none" stroke="#519e73" opacity=".48" strokeWidth="1.4">
            <Etching count={38} step={10} path="M0 765 Q127 711 331 869T720 959" />
          </g>
        </g>
        <rect width="720" height="1000" filter="url(#grain)" opacity=".26" style={{mixBlendMode: 'soft-light'}} />
      </svg>
    </div>
  )
}
