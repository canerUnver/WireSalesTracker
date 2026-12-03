package com.wiresales.quote;

/** All enums of the quote feature. Stored as strings (EnumType.STRING). */
public final class QuoteEnums {

	private QuoteEnums() {
	}

	public enum QuoteStatus {
		DRAFT, SENT, NEGOTIATING, WON, LOST, EXPIRED, SUPERSEDED,
		/** Terminal status of a DRAFT the plant decided not to quote; excluded from every report metric. */
		NOT_QUOTED;

		/** DRAFT, SENT or NEGOTIATING: the statuses reassigned on deactivation and shown in "My open quotes". */
		public boolean isOpen() {
			return this == DRAFT || this == SENT || this == NEGOTIATING;
		}

		/** SENT or NEGOTIATING: a price is out with the customer. Follow-ups and expiry apply only here. */
		public boolean isLive() {
			return this == SENT || this == NEGOTIATING;
		}
	}

	public enum Currency {
		USD, EUR, TRY
	}

	public enum Incoterm {
		EXW(false), FCA(false), FOB(false), CFR(true), CIF(true), CPT(true), CIP(true), DAP(true), DPU(true), DDP(true);

		private final boolean freightIncluded;

		Incoterm(boolean freightIncluded) {
			this.freightIncluded = freightIncluded;
		}

		/** True for the terms where the seller pays the main carriage (CFR, CIF, CPT, CIP, DAP, DPU, DDP). */
		public boolean freightIncluded() {
			return freightIncluded;
		}
	}

	public enum Unit {
		TON, KG, ROLL, PIECE, M2
	}

	public enum ProductCategory {
		GALVANIZED_WIRE, BLACK_ANNEALED_WIRE, WELDED_MESH_PANEL, WELDED_FENCE_ROLL, OTHER
	}

	public enum Coating {
		NONE, GALVANIZED, PVC
	}

	public enum BalanceMethod {
		CAD_DP, DA, LC_AT_SIGHT, LC_DEFERRED, OPEN_ACCOUNT_INSURED
	}

	public enum LostReason {
		PRICE, LEAD_TIME, COMPETITOR, SPEC_NOT_AVAILABLE, PAYMENT_TERMS, MOQ_QUANTITY, PROJECT_CANCELLED,
		FREIGHT_LOGISTICS, COMPLIANCE, TRADE_MEASURE, NO_RESPONSE, OTHER,
		/** Our-side reasons: reported in missed sales, excluded from win-rate denominators. */
		PRICE_WITHDRAWN_OUR_SIDE, CAPACITY_DECLINED;

		public boolean ourSide() {
			return this == PRICE_WITHDRAWN_OUR_SIDE || this == CAPACITY_DECLINED;
		}
	}

	/** Where an inquiry came from (quote, lead and customer). */
	public enum InquirySource {
		FAIR, WEBSITE, AGENT, B2B_PLATFORM, REFERRAL, REPEAT, COLD_OUTREACH, OTHER
	}

	public enum NotQuotedReason {
		SPEC_NOT_PRODUCED, QTY_TOO_SMALL, PRICE_NOT_COMPETITIVE, CAPACITY, CUSTOMER_RISK, OTHER
	}

	/** Order confirmation after a win: PI sent, advance and/or L/C received. */
	public enum OrderStatus {
		AWAITING_CONFIRMATION, CONFIRMED, CANCELLED
	}

	public enum CancelReason {
		NO_ADVANCE, NO_LC, CUSTOMER_CANCELLED, PRICE_DISPUTE, OTHER,
		/** Set by the daily job only; a user cannot choose it. */
		AUTO_CLOSED
	}

	public enum CompetitorOrigin {
		CN, IN, EG, TR_DOMESTIC, EU, OTHER
	}

	public enum ActivityType {
		STATUS_CHANGE, FOLLOW_UP, REVISION, REASSIGN, SYSTEM,
		/** "Ertele": the next follow-up date was moved without a contact. Not a follow-up for any report. */
		RESCHEDULE
	}

	public enum FollowUpChannel {
		EMAIL, PHONE, WHATSAPP, VISIT, OTHER
	}

	public enum FollowUpOutcome {
		NO_RESPONSE, CUSTOMER_CONSIDERING, COUNTER_OFFER, QUESTIONS, ACCEPTED, REJECTED
	}
}
