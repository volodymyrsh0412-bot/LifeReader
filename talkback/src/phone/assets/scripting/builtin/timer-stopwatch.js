// Tajmer i sekundomir. Vbudovanyi skrypt Niky (sproshchenyj analoh skryptu shpak dlia SandFly).
export const manifest = {
  id: 'timer-stopwatch',
  name: 'Таймер і секундомір',
  version: '1.1',
  author: 'shpak (SandFly), Nika',
  description: 'Таймер зворотного відліку і секундомір. Кожну дію можна призначити на жест або клавішу на сторінці скрипта. Таймер звучить, поки екран увімкнений; якщо екран був вимкнений, про завершення повідомить при першому ввімкненні.',
  permissions: ['speech', 'input'],
  commands: [
    { id: 'timer', title: 'Таймер: запустити або дізнатися час', menu: true },
    { id: 'timer_pause', title: 'Таймер: пауза або продовження', menu: true },
    { id: 'timer_stop', title: 'Таймер: зупинити', menu: true },
    { id: 'stopwatch', title: 'Секундомір: запустити або дізнатися час', menu: true },
    { id: 'stopwatch_pause', title: 'Секундомір: пауза або продовження', menu: true },
    { id: 'stopwatch_stop', title: 'Секундомір: зупинити', menu: true },
  ],
  settings: [
    { key: 'minutes', type: 'number', title: 'Таймер за замовчуванням, хвилин', summary: 'На стільки хвилин запускається таймер одним жестом', default: 5 },
    { key: 'repeat', type: 'number', title: 'Скільки разів повторити сигнал про завершення', default: 3 },
  ],
};

// Version 1.1 (Nika 837): the stopwatch and the timer of Nika itself, so there is only one of each. They also speak with
// the locked screen, as often as it is set in "Clock, timer and stopwatch".
const run = (action) => {
  const minutes = Number(backtalk.settings.get('minutes'));
  const repeats = Math.max(1, Math.min(10, Math.round(Number(backtalk.settings.get('repeat')) || 3)));
  backtalk.system.clock(action, minutes > 0 ? minutes : 5, repeats);
};

for (const id of ['timer', 'timer_pause', 'timer_stop', 'stopwatch', 'stopwatch_pause', 'stopwatch_stop']) {
  backtalk.onCommand(id, () => run(id));
}
