/**
 * 原创卡通「小迹 ResearchDesk 助手」。
 * 书页头 + 圆眼镜 + 青色书签。三种状态：idle / thinking / speaking。
 */
type Props = {
  size?: number;
  state?: 'idle' | 'thinking' | 'speaking';
};

export function XiaoJi({ size = 84, state = 'idle' }: Props) {
  const mouthPath =
    state === 'speaking'
      ? 'M36 64 Q50 78 64 64'
      : state === 'thinking'
        ? 'M44 66 Q50 70 56 66'
        : 'M42 64 Q50 70 58 64';

  return (
    <svg className={`xiao-${state}`}
      viewBox="0 0 100 120"
      width={size}
      height={(size * 120) / 100}
      xmlns="http://www.w3.org/2000/svg"
      aria-label="卡通助手小迹"
      role="img"
    >
      <path d="M50 24V12" stroke="#203a5f" strokeWidth="4"/><circle cx="50" cy="10" r="6" fill="#167d8d"/>
      <rect x="8" y="24" width="84" height="54" rx="22" fill="#e0f2f1" stroke="#203a5f" strokeWidth="3"/>
      <rect x="18" y="34" width="64" height="24" rx="12" fill="#203a5f"/>
      {[36,64].map(x=><circle key={x} cx={x} cy="46" r={state==='thinking'?2:4} fill="#a5efe7"/>)}
      {/* 微笑/思考/说话嘴 */}
      <path d={mouthPath} fill="none" stroke="#2b2b2b" strokeWidth="1.8" strokeLinecap="round" />

      {/* 身体：白大褂 + 胸牌 */}
      <g>
        <path
          d="M28 78 L72 78 L76 110 L24 110 Z"
          fill="#f4f7fb"
          stroke="#4a5b70"
          strokeWidth="1.5"
        />
        <rect x="44" y="86" width="12" height="8" fill="#e74c3c" opacity="0.85" />
        <text x="50" y="92" textAnchor="middle" fontSize="5" fill="#fff" fontWeight="bold">
          迹
        </text>
      </g>

      {/* 轻微晃动动画 hint */}
      {state === 'speaking' && (
        <g className="wave" opacity="0.6">
          <path d="M6 60 Q10 55 14 60" fill="none" stroke="var(--teal-700)" strokeWidth="1.2" />
          <path d="M86 60 Q90 55 94 60" fill="none" stroke="var(--teal-700)" strokeWidth="1.2" />
        </g>
      )}
    </svg>
  );
}