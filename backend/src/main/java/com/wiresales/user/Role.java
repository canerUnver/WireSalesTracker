package com.wiresales.user;

/** A MANAGER has every REP permission. Checks are "requires REP" (any active user) or "requires MANAGER". */
public enum Role {
	REP, MANAGER
}
