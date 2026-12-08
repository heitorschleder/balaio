import { Ban, CircleCheck, CircleHelp, CircleX, Clock, Truck, UserCheck } from 'lucide-react-native';

import { colors } from '../theme';
import { statusView } from './status';

describe('statusView', () => {
  it.each([
    ['READY_FOR_PICKUP', 'Waiting for courier', Clock, colors.neutralFg],
    ['ASSIGNED', 'Assigned to you', UserCheck, colors.warningFg],
    ['PICKED_UP', 'On the way', Truck, colors.infoFg],
    ['DELIVERED', 'Delivered', CircleCheck, colors.successFg],
    ['DELIVERY_FAILED', 'Delivery failed', CircleX, colors.dangerFg],
    ['CANCELLED', 'Cancelled', Ban, colors.neutralFg],
  ] as const)('%s → %s', (status, text, icon, fg) => {
    const view = statusView(status);
    expect(view.text).toBe(text);
    expect(view.icon).toBe(icon);
    expect(view.fg).toBe(fg);
  });

  it('shows a status a newer server sends as it is, in the neutral tone', () => {
    const view = statusView('RETURNED_TO_SELLER');
    expect(view).toEqual({ text: 'RETURNED_TO_SELLER', icon: CircleHelp, bg: colors.neutralBg, fg: colors.neutralFg });
  });
});
