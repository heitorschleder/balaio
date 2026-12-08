/** Shapes of the shipping service's courier API (services/shipping, CourierController). */

/** CANCELLED: the order was refunded before pickup. */
export type ShipmentStatus = 'READY_FOR_PICKUP' | 'ASSIGNED' | 'PICKED_UP' | 'DELIVERED' | 'DELIVERY_FAILED' | 'CANCELLED';

export type FailureReason = 'RECIPIENT_ABSENT' | 'ADDRESS_NOT_FOUND' | 'REFUSED' | 'DAMAGED';

/** A package waiting for a courier: no street and no tracking code until someone claims it. */
export type AvailableShipment = {
  id: string;
  sellerName: string;
  district: string;
  city: string;
  state: string;
  itemCount: number;
  readySince: string;
};

export type Address = {
  recipient: string;
  street: string;
  number: string;
  complement?: string;
  district: string;
  city: string;
  state: string;
  postalCode: string;
};

export type Item = { sku: string; title: string; quantity: number };

export type CourierShipment = {
  id: string;
  trackingCode: string;
  status: ShipmentStatus;
  sellerName: string;
  address: Address;
  items: Item[];
  failureReason?: FailureReason;
  /** The order was refunded after pickup: the package goes back to the seller. */
  returnToSeller?: boolean;
  updatedAt: string;
};

/** One GPS point as the device recorded it; `recordedAt` is the key the server deduplicates on. */
export type PositionPoint = {
  lat: number;
  lng: number;
  recordedAt: string;
  accuracyM?: number;
};

export type PositionsResult = { accepted: number; duplicates: number };
