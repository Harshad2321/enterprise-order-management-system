// One stencil for the site masthead and the painted trailer livery.
export function Mark() {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 54 32"
      width="42"
      height="25"
      fill="currentColor"
    >
      <path d="M0 30 12 2h11L11 30zm15 0L27 2h11L26 30zm15 0L42 2h8l4 28H43l-1-10-5 10z" />
    </svg>
  );
}
function Wheel({ x }: { x: number }) {
  return (
    <g transform={"translate(" + x + " 187)"}>
      <circle r="20" fill="#22251f" />
      <circle r="15.5" stroke="#54554d" fill="none" />
      <circle r="12" fill="#dad8ca" />
      <circle r="9" fill="#858579" />
      <circle r="5" fill="#363831" />
      {Array.from({ length: 8 }, (_, i) => (
        <circle
          key={i}
          transform={"rotate(" + 45 * i + ")"}
          cy="7.5"
          r="1.2"
          fill="#eceadd"
          stroke="none"
        />
      ))}
    </g>
  );
}
export function Freight() {
  return (
    <svg
      className="freight"
      aria-hidden="true"
      viewBox="0 0 660 236"
      fill="none"
      stroke="#24261f"
      strokeWidth="1.7"
      strokeLinejoin="round"
    >
      <defs>
        <pattern id="rib" width="10" height="12" patternUnits="userSpaceOnUse">
          <path
            d="M2 0v12"
            stroke="#282820"
            strokeOpacity=".12"
            strokeWidth="1"
          />
        </pattern>
        <pattern
          id="haz"
          width="14"
          height="14"
          patternUnits="userSpaceOnUse"
          patternTransform="rotate(30)"
        >
          <rect width="7" height="14" fill="#23251f" stroke="none" />
        </pattern>
      </defs>
      <circle cx="492" cy="90" r="82" fill="#ffb381" stroke="none" />
      <g stroke="#a7a695" strokeWidth="1.2">
        <path d="M8 157h636M0 171h660M31 148V95h47v51m-36-52V77h18v17m461 58v-52l46-21v21l47-21v73m-20-67V52h10v32m-10-25h10M175 75V31h127v42m-131-41 30-14h66l35 14m-61-13v14m-52 0v31m6-31v31m-6-28 6 8-6 8 6 8M280 33v11m-4 0h8v5h-8z" />
        <path d="M64 59h52m-36-7h57m206-20h62m-36 7h19m163-10h32M15 207h630m-517 10h255m25 0h43m-324 8h63m308-8h99" />
      </g>
      <path d="M53 205h565" strokeWidth="4" opacity=".2" />
      <path d="M58 157h498v28H78v-12H58z" fill="#3d3e35" />
      <path d="M67 56h399v103H67z" fill="#f9f6e8" />
      <path d="M68 57h397v94H68z" fill="url(#rib)" stroke="none" />
      <path
        d="M64 54h404v5H64zm0 97h404v10H64zM67 59h6v92h-6zm391 0h7v92h-7z"
        fill="#c1c0b4"
      />
      <path
        d="M76 155h378"
        stroke="#f85b20"
        strokeDasharray="19 18"
        strokeWidth="4"
      />
      <path
        d="M382 61h23l-38 88h-23zm32 0h23l-38 88h-23zm32 0h10v30l-25 58h-23z"
        fill="#ff5c1c"
        stroke="none"
      />
      <g
        transform="translate(106 89) scale(1.15)"
        color="#292b23"
        stroke="none"
      >
        <Mark />
      </g>
      <text
        x="161"
        y="119"
        fontFamily="Arial,sans-serif"
        fontWeight="900"
        fontSize="39"
        letterSpacing="-2"
        fill="#262820"
        stroke="none"
      >
        Meridian
      </text>
      <path
        d="M112 167h75l12 16H91zm112 2h129v17H224zm144-6h6v26h-6z"
        fill="#b6b6ab"
      />
      <path d="M229 175h119M367 190h10" />
      <path
        d="M469 158V71q0-14 13-14h25q12 0 23 14l24 39 28 9q11 4 11 17v40h-19q-5-18-26-18t-27 18h-52z"
        fill="#ff5c1c"
      />
      <path d="M475 85h51l19 28h-70z" fill="#282c28" />
      <path
        d="M481 89h19v20h-19zm25 0h18l13 20h-31z"
        fill="#b6c5bf"
        stroke="none"
      />
      <path d="M471 79h66l-3-4h-63zm30 5v83h18l17-18h20v-31m-87 19h29m7-15h11m42 1h29m-11 5h17v22h-17zm0 5h17m-17 6h17m-17 5h17" />
      <path
        d="M540 96h9v18h-9zM471 165h44v18h-44zm102-6h25v20h-25z"
        fill="#d9d6c7"
      />
      <path d="M577 162h19v13h-19z" fill="url(#haz)" stroke="none" />
      <path d="M401 166h63v21h-63z" fill="#c8c6b9" />
      <path d="M410 166v21m44-21v21m20-17h37m-37 6h37" />
      {[120, 164, 432, 548].map((x) => (
        <Wheel x={x} key={x} />
      ))}
      <path d="M20 164h36m-45 14h28m568 16h40" />
      <path d="M613 205l6-25h4l6 25z" fill="#ff5c1c" />
      <path d="M615 196h12" stroke="#fff9eb" strokeWidth="5" />
    </svg>
  );
}
