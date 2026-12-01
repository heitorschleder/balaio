import { render, screen } from '@testing-library/react-native';
import { Truck } from 'lucide-react-native';

import { Icon, ICON_SIZE } from './Icon';

describe('Icon', () => {
  it('is an image with an accessible name when it has a label', async () => {
    await render(<Icon icon={Truck} label="On the way" />);
    const icon = screen.getByLabelText('On the way');
    expect(icon.props.accessibilityRole ?? icon.props.role).toBe('image');
  });

  it('is hidden from screen readers without a label', async () => {
    await render(<Icon icon={Truck} testID="plain" />);
    expect(screen.queryByLabelText(/./)).toBeNull();
    const icon = screen.getByTestId('plain', { includeHiddenElements: true });
    expect(icon.props.accessibilityElementsHidden).toBe(true);
    expect(icon.props.importantForAccessibility).toBe('no-hide-descendants');
  });

  it('uses the three sizes of the scale', () => {
    expect(ICON_SIZE).toEqual({ sm: 16, md: 20, lg: 24 });
  });
});
