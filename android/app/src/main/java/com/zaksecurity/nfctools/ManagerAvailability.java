package com.zaksecurity.nfctools;

/** UI availability decisions, independent of Android UI. Does not grant authorization. */
final class ManagerAvailability {
    enum Reason {
        READY("Available"),
        NOT_SCANNED("Scan a physical tag first."),
        ALREADY_REGISTERED("This personal test tag is already registered."),
        UID_UNKNOWN("The tag's hardware ID was not available."),
        NOT_REGISTERED("Not registered as a new blank personal test tag."),
        CONTENT_CHANGED("The tag's content changed since local registration; editing is not authorized."),
        NOT_BLANK("Tag contains data or is not confirmed blank and writable."),
        NOT_FORMATTABLE("Tag is already formatted or Android cannot initialize it."),
        UNSUPPORTED_CHIP("Chip is not recognized as NTAG213, NTAG215 or NTAG216."),
        CONFIG_UNAVAILABLE("Chip configuration could not be read."),
        CONFIG_LOCKED("Chip configuration is permanently locked."),
        UNSUPPORTED_SETTINGS("Chip has advanced or restricted settings this app cannot change."),
        PASSWORD_STATE_MISMATCH("Password state differs from the app-managed state."),
        PASSWORD_ON("Write password protection is already enabled."),
        PASSWORD_OFF("Write password protection is not enabled."),
        COUNTER_ON("Hardware counter is already enabled."),
        COUNTER_OFF("Hardware counter is already disabled."),
        NEED_PASSWORD_DISABLE("Disable app-managed write protection with the current password before editing NDEF."),
        WRITE_UNAVAILABLE("Android reports this tag is not writable or writability is unknown."),
        CAPACITY_UNKNOWN("Tag capacity is unavailable."),
        TOO_LARGE("Draft exceeds the tag's available NDEF capacity."),
        NO_RECORD("No record is available to edit."),
        NO_DRAFT_CHANGE("No changes to apply yet."),
        BACKUP_REQUIRED("Save a backup of this scan before changing password settings."),
        LIMITED_ATTEMPTS("The chip has a password-attempt limit. Use the original provisioning software to change protection."),
        COUNTER_PASSWORD("The password also protects the counter. Changing protection is not supported."),
        READ_WRITE_PROTECTED("Only publicly readable, write-password-protected tags are supported for password changes."),
        MANAGED_STATE_CHANGED("This tag was previously registered here. Restore its app-managed state before changing settings.");
        final String message;
        Reason(String message){this.message=message;}
    }
    static Reason registration(boolean scanned, boolean uid, boolean enrolled, boolean blank, boolean knownModel,NtagProfile.Config c){
        if(!scanned)return Reason.NOT_SCANNED;
        if(enrolled)return Reason.ALREADY_REGISTERED;
        if(!uid)return Reason.UID_UNKNOWN;
        if(!blank)return Reason.NOT_BLANK;
        if(knownModel&&c==null)return Reason.CONFIG_UNAVAILABLE;
        if(c!=null&&c.configLocked())return Reason.CONFIG_LOCKED;
        if(c!=null&&c.protectedMemory())return Reason.PASSWORD_ON;
        if(c!=null&&!c.basicPersonalSettings())return Reason.UNSUPPORTED_SETTINGS;
        return Reason.READY;
    }
    static Reason hardware(boolean scanned, boolean enrolled, boolean previous, boolean knownModel, NtagProfile.Config c,boolean expectedPassword){
        if(!scanned)return Reason.NOT_SCANNED;
        if(!knownModel)return Reason.UNSUPPORTED_CHIP;
        if(c==null)return Reason.CONFIG_UNAVAILABLE;
        if(c.configLocked())return Reason.CONFIG_LOCKED;
        if(!c.basicPersonalSettings())return Reason.UNSUPPORTED_SETTINGS;
        if(!enrolled)return previous?Reason.CONTENT_CHANGED:Reason.NOT_REGISTERED;
        if(c.protectedMemory()!=expectedPassword)return Reason.PASSWORD_STATE_MISMATCH;
        return Reason.READY;
    }
    static Reason content(boolean scanned, boolean enrolled,boolean previous,boolean writable,NtagProfile.Config c,boolean expectedPassword){
        if(!scanned)return Reason.NOT_SCANNED;
        if(!enrolled)return previous?Reason.CONTENT_CHANGED:Reason.NOT_REGISTERED;
        if(expectedPassword||(c!=null&&c.protectedMemory()))return Reason.NEED_PASSWORD_DISABLE;
        if(!writable)return Reason.WRITE_UNAVAILABLE;
        return Reason.READY;
    }
    static Reason option(Reason hardware,NtagProfile.Config c,String operation){
        if(hardware!=Reason.READY)return hardware;
        if(c==null)return Reason.CONFIG_UNAVAILABLE;
        switch(operation){
          case "password-enable":return c.protectedMemory()?Reason.PASSWORD_ON:Reason.READY;
          case "password-change":
          case "password-disable":return c.protectedMemory()?Reason.READY:Reason.PASSWORD_OFF;
          case "counter-enable":return c.counterEnabled()?Reason.COUNTER_ON:Reason.READY;
          case "counter-disable":return c.counterEnabled()?Reason.READY:Reason.COUNTER_OFF;
          default:return Reason.UNSUPPORTED_SETTINGS;
        }
    }
    static Reason verifyPassword(boolean scanned,boolean uid,boolean knownModel,NtagProfile.Config c){
        if(!scanned)return Reason.NOT_SCANNED;
        if(!uid)return Reason.UID_UNKNOWN;
        if(!knownModel)return Reason.UNSUPPORTED_CHIP;
        if(c==null)return Reason.CONFIG_UNAVAILABLE;
        if(!c.protectedMemory())return Reason.PASSWORD_OFF;
        return Reason.READY;
    }
    /** Verification is not authority to edit unrelated fields or register an existing tag. */
    static Reason existingPassword(Reason verification,NtagProfile.Config c,boolean previous,boolean backup){
        if(verification!=Reason.READY)return verification;
        if(c==null)return Reason.CONFIG_UNAVAILABLE;
        if(!c.protectedMemory())return Reason.PASSWORD_OFF;
        if(previous)return Reason.MANAGED_STATE_CHANGED;
        if(c.configLocked())return Reason.CONFIG_LOCKED;
        if(c.readWriteProtection())return Reason.READ_WRITE_PROTECTED;
        if(c.counterProtected())return Reason.COUNTER_PASSWORD;
        if(c.failedAttemptLimit()!=0)return Reason.LIMITED_ATTEMPTS;
        if(!backup)return Reason.BACKUP_REQUIRED;
        return Reason.READY;
    }
    static Reason apply(Reason content,int capacity,int size,boolean changed){
        if(content!=Reason.READY)return content;
        if(capacity<0)return Reason.CAPACITY_UNKNOWN;
        if(size>capacity)return Reason.TOO_LARGE;
        if(!changed)return Reason.NO_DRAFT_CHANGE;
        return Reason.READY;
    }
}
