/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;

/** An application user with fixed account details and mutable custom properties. */
public final class AppUser {
    private final String id;
    private final String userName;
    private final String fullName;
    private final EnumSet<UserLevel> userLevel;
    private final String email;
    private final String phone;
    private final Instant lastLoginAt;
    private final boolean isActive;
    private final String cultureCode;
    private final String languageCode;
    private final String remarks;
    private final Map<String, Object> properties = new LinkedHashMap<>();

    //  ● Construction
    /** Captures the account details supplied by the host. */
    private AppUser(Builder builder) {
        id = builder.id;
        userName = builder.userName;
        fullName = builder.fullName;
        userLevel = builder.userLevel.clone();
        email = builder.email;
        phone = builder.phone;
        lastLoginAt = builder.lastLoginAt;
        isActive = builder.isActive;
        cultureCode = builder.cultureCode;
        languageCode = builder.languageCode;
        remarks = builder.remarks;
    }
    /** Starts a user description with no assigned levels. */
    public static Builder builder() {
        return new Builder();
    }

    //  ● Account details
    /** Returns the stable user ID. */
    public String id() {
        return id;
    }
    /** Returns the login name. */
    public String userName() {
        return userName;
    }
    /** Returns the full name. */
    public String fullName() {
        return fullName;
    }
    /** Returns a copy of the assigned levels. */
    public EnumSet<UserLevel> userLevel() {
        return userLevel.clone();
    }
    /** Returns the email address. */
    public String email() {
        return email;
    }
    /** Returns the phone number. */
    public String phone() {
        return phone;
    }
    /** Returns the last login instant, if known. */
    public Instant lastLoginAt() {
        return lastLoginAt;
    }
    /** Returns whether the account is active. */
    public boolean isActive() {
        return isActive;
    }
    /** Returns the preferred UI culture code. */
    public String cultureCode() {
        return cultureCode;
    }
    /** Returns the preferred language code. */
    public String languageCode() {
        return languageCode;
    }
    /** Returns the account remarks. */
    public String remarks() {
        return remarks;
    }
    /** Returns the live collection of custom properties for this user. */
    public Map<String, Object> properties() {
        return properties;
    }

    //  ● Assigned privileges
    /** Returns whether the administrator flag is explicitly assigned. */
    public boolean isAdmin() {
        return userLevel.contains(UserLevel.Admin);
    }
    /** Returns whether the God flag is explicitly assigned. */
    public boolean isGod() {
        return userLevel.contains(UserLevel.God);
    }

    /** Collects the init-only account properties of the C# AppUser. */
    public static final class Builder {
        private String id;
        private String userName;
        private String fullName;
        private EnumSet<UserLevel> userLevel = EnumSet.noneOf(UserLevel.class);
        private String email;
        private String phone;
        private Instant lastLoginAt;
        private boolean isActive;
        private String cultureCode;
        private String languageCode;
        private String remarks;

        //  ● Construction
        /** Creates an empty user description. */
        private Builder() {
        }
        /** Builds an independent user from the current details. */
        public AppUser build() {
            return new AppUser(this);
        }

        //  ● Account details
        /** Sets the stable user ID. */
        public Builder id(String value) {
            id = value;
            return this;
        }
        /** Sets the login name. */
        public Builder userName(String value) {
            userName = value;
            return this;
        }
        /** Sets the full name. */
        public Builder fullName(String value) {
            fullName = value;
            return this;
        }
        /** Sets the assigned levels. */
        public Builder userLevel(EnumSet<UserLevel> value) {
            userLevel = value.clone();
            userLevel.remove(UserLevel.None);
            return this;
        }
        /** Sets the email address. */
        public Builder email(String value) {
            email = value;
            return this;
        }
        /** Sets the phone number. */
        public Builder phone(String value) {
            phone = value;
            return this;
        }
        /** Sets the last login instant, if known. */
        public Builder lastLoginAt(Instant value) {
            lastLoginAt = value;
            return this;
        }
        /** Sets whether the account is active. */
        public Builder isActive(boolean value) {
            isActive = value;
            return this;
        }
        /** Sets the preferred UI culture code. */
        public Builder cultureCode(String value) {
            cultureCode = value;
            return this;
        }
        /** Sets the preferred language code. */
        public Builder languageCode(String value) {
            languageCode = value;
            return this;
        }
        /** Sets the account remarks. */
        public Builder remarks(String value) {
            remarks = value;
            return this;
        }
    }
}
