import { distanceM, sandboxRoute } from './route';

const ID = '7f1c2a9e-3b4d-4e5f-8a6b-1c2d3e4f5a6b';

describe('sandbox route', () => {
  it('starts at the state capital', () => {
    const start = sandboxRoute(ID, 'PR')(0);
    expect(start.lat).toBeCloseTo(-25.4284, 6);
    expect(start.lng).toBeCloseTo(-49.2733, 6);
  });

  it('gives the same route for the same shipment', () => {
    expect(sandboxRoute(ID, 'PR')(7)).toEqual(sandboxRoute(ID, 'PR')(7));
    expect(sandboxRoute(ID, 'PR')(7)).not.toEqual(sandboxRoute('another-shipment', 'PR')(7));
  });

  it('moves at most 50 m per tick and stops 1 to 3 km from the start', () => {
    const at = sandboxRoute(ID, 'SP');
    for (let tick = 1; tick < 200; tick++) {
      expect(distanceM(at(tick - 1), at(tick))).toBeLessThanOrEqual(50);
    }
    const end = distanceM(at(0), at(1000));
    expect(end).toBeGreaterThanOrEqual(1000);
    expect(end).toBeLessThanOrEqual(3000);
    expect(at(1000)).toEqual(at(2000));
  });

  it('starts in São Paulo for an unknown state', () => {
    const start = sandboxRoute(ID, 'XX')(0);
    expect(start.lat).toBeCloseTo(-23.5505, 6);
    expect(start.lng).toBeCloseTo(-46.6333, 6);
  });
});
