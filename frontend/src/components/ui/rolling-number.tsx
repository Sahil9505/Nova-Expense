import { useEffect, useState } from 'react';
import { animate, useReducedMotion } from 'framer-motion';
import { formatCurrency } from '@/lib/utils';

interface RollingNumberProps {
  value: number;
  currency: string;
}

export function RollingNumber({ value, currency }: RollingNumberProps) {
  const prefersReduced = useReducedMotion();
  const [display, setDisplay] = useState(value);

  useEffect(() => {
    if (prefersReduced) {
      setDisplay(value);
      return;
    }
    const controls = animate(display, value, {
      duration: 0.35,
      ease: 'easeOut',
      onUpdate: (latest) => setDisplay(latest),
    });
    return () => controls.stop();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [value, prefersReduced]);

  return <>{formatCurrency(display, currency)}</>;
}
