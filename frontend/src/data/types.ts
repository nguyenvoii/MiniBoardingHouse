// Kiểu dữ liệu khớp với DTO của backend (xem docs/API_PHI.md và Swagger).
export interface Dashboard {
  propertyId: number | null; asOf: string; totalRooms: number; rentedRooms: number; vacantRooms: number; otherRooms: number;
  occupancyPercent: number; revenueThisMonth: number; billedThisMonth: number; expenseThisMonth: number;
  outstandingDebt: number; unpaidInvoices: number; overdueInvoices: number; expiringSoonContracts: number; contractsEndingIn30Days: number;
}

export interface Period {
  billingPeriodId: number; propertyId: number; monthYear: string; status: string; creationDate: string; roomCount: number; totalAmount: number;
  rentBillingMode: 'ARREARS' | 'ADVANCE'; utilityReadingMonth: string; rentPeriod: string; utilityPeriod: string; needsRecalculation: boolean;
  utilityProviderBill: number | null;
}
export interface EligibleContract { contractId: number; roomId: number; roomCode: string; tenantId: number; tenantName: string; contractStatus: string }
export interface Issue { roomCode: string | null; message: string }
export interface MaintenanceCharge {
  chargeTo: 'LANDLORD' | 'TENANT' | 'UNDECIDED';
  chargeReason: string | null;
  chargeConfirmed: boolean;
  chargeConfirmedAt: string | null;
  rejectReason: string | null;
  billed: boolean;
  repairCost: number | null;
}
export interface FeeItem {
  detailId: number; itemName: string; quantity: number; unitPrice: number; subtotal: number;
  sourceRequestId?: number | null; sourceChargeId?: number | null; period: string;
}
export interface Fee {
  calculatedFeeId: number; roomId: number; roomCode: string; contractId: number; tenantId: number; tenantName: string;
  rentAmount: number; electricAmount: number; waterAmount: number; serviceAmount: number; surchargeAmount: number;
  discountAmount: number; latePenaltyAmount: number; totalCalculatedAmount: number; items: FeeItem[];
}
export interface Calculation { period: Period; fees: Fee[]; warnings: Issue[] }
export interface Anomaly { calculatedFeeId: number; roomCode: string; total: number; average: number }

export interface Invoice {
  invoiceId: number; invoiceCode: string; calculatedFeeId: number; tenantId: number; tenantName: string; roomId: number; roomCode: string;
  monthYear: string; issueDate: string; dueDate: string; totalAmount: number; paidAmount: number; remainingAmount: number;
  paymentStatus: string; shareLink: string | null; pdfUrl: string | null;
}
export interface InvoiceDetail {
  invoice: Invoice; rentAmount: number; electricAmount: number; waterAmount: number; serviceAmount: number;
  surchargeAmount: number; discountAmount: number; latePenaltyAmount: number;
  items: Array<{ itemName: string; quantity: number; unitPrice: number; subtotal: number }>;
}
export interface MonthSummary { monthYear: string; totalAmount: number; paidAmount: number; remainingAmount: number; rooms: Array<{ roomId: number; roomCode: string; invoiceCode: string; totalAmount: number; paidAmount: number; remainingAmount: number; paymentStatus: string }> }

export interface Payment {
  transactionId: number; invoiceId: number; invoiceCode: string; method: string; transactionCode: string | null; amountPaid: number;
  paymentDate: string; receivedByUserId: number | null; receivedByName: string | null; status: string;
}
export interface QrInfo { payment: Payment; bankName: string; accountNumber: string; accountHolder: string; qrImageUrl: string | null; transferContent: string; autoConfirm: boolean }

export interface Contract {
  contractId: number; contractCode: string; roomId: number; roomCode: string; tenantId: number; tenantName: string; templateId: number | null;
  startDate: string; endDate: string; monthlyRentPrice: number; depositAmount: number; paymentCycleMonths: number; paymentDueDay: number;
  paymentMethod: 'CASH' | 'TRANSFER' | 'BOTH' | null;
  lateFeePerDay: number | null; electricTerms: string | null; waterTerms: string | null; serviceTerms?: string | null; depositRefundConditions: string | null;
  digitalSignatureUrl: string | null; pdfContractUrl: string | null; status: string; createdAt: string;
  version: number | null; signatures: ContractSignature[];
  openChangeRequest: { requestId: number; versionNo: number; clauseText: string; reason: string; createdAt: string } | null;
  electricUnitPrice: number | null; waterUnitPrice: number | null; rentIncreaseNoticeDays: number | null;
  handoverElectricMeter: number | null; handoverWaterMeter: number | null;
}
export interface ContractSignature { party: string; signedAt: string; method: string; hasPaperScan?: boolean }
export interface ContractVersion {
  versionNo: number; createdAt: string; reason: string | null; contentSnapshot: string; signatures: ContractSignature[];
}
export interface ContractAddendum {
  addendumNo: number; type: string; newEndDate: string | null; newMonthlyRent: number | null; newElectricPrice?: number | null; newWaterPrice?: number | null;
  effectiveFrom: string | null; note: string | null; status: string;
  tenantSigned: boolean; tenantSignedAt: string | null; landlordSigned: boolean; landlordSignedAt: string | null;
}
export interface ContractSubmit { contract: Contract; temporaryPassword: string | null }
export interface Adjustment { adjustmentId: number; adjustmentType: string; oldValue: string | null; newValue: string | null; adjustedBy: number | null; adjustedAt: string }
export interface ContractDetail { contract: Contract; adjustments: Adjustment[] }

export interface RevenueReport {
  propertyId: number | null; year: number; months: Array<{ month: number; revenue: number; expense: number; profit: number }>;
  totalRevenue: number; totalExpense: number; totalProfit: number;
  from: string; to: string; groupBy: 'DAY' | 'WEEK' | 'MONTH';
  periods: Array<{ label: string; from: string; to: string; revenue: number; expense: number; profit: number;
    landlordExpense: number; repairAdvanced: number }>;
  totals: RevenueTotals;
  comparison: { from: string; to: string; totals: RevenueTotals; revenueChangePercent: number | null;
    expenseChangePercent: number | null; profitChangePercent: number | null; landlordExpenseChangePercent: number | null };
  expenseBreakdown: Array<{ key: string; label: string; description: string; borneBy: 'LANDLORD' | 'TENANT_ADVANCE' | 'SHARED';
    amount: number; count: number }>;
  repairAdvance: { advanced: number; recovered: number; pending: number; unbilled: number };
  customerAdjustments: { refunded: number; unusedRentCredit: number; discounts: number };
}

interface RevenueTotals {
  revenue: number; expense: number; profit: number; landlordExpense: number; advanceNotRecovered: number;
}

export interface Staff { userId: number; fullName: string; email: string | null; phoneNumber: string | null; status: string; roles: string[] }
export interface ActivityLog { logId: number; userId: number; userFullName: string; actionType: string; description: string; ipAddress: string | null; createdAt: string }
export interface Notification { userNotificationId: number; title: string; content: string; referenceType: string | null; referenceId: number | null; isRead: boolean; createdAt: string }
