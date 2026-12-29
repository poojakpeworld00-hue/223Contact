package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.data.source.SmsCat
import com.contacts.phone.sms.call.blocker.data.source.classify
import com.contacts.phone.sms.call.blocker.data.source.otpIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmsClassifyTest {
    @Test fun otp() {
        assertEquals("482 913", otpIn("482 913 is your Amazon verification code. Do not share it."))
        assertEquals("5521", otpIn("Your OTP is 5521 for login"))
        assertNull(otpIn("Rs 2,450.00 debited from A/c XX4821"))
        assertEquals("4821", otpIn("Your login code: 4821"))
        assertEquals("482913", otpIn("OTP for txn of Rs 500 at Amazon is 482913"))
        assertNull(otpIn("Use code 2024 to get 20% off"))
        assertEquals(SmsCat.Otp, classify("VM-AMAZON", "Your Amazon verification code is 482913", blocked = false, saved = false))
    }

    @Test fun categories() {
        assertEquals(SmsCat.Transactions, classify("AD-HDFCBK", "Rs 2,450.00 debited from A/c XX4821 at SWIGGY. Avl bal Rs 18,230.55", false, false))
        assertEquals(SmsCat.Transactions, classify("AX-SBIINB", "Rs 500 debited from A/c XX1234. Avl bal Rs 12345. Never share your OTP or PIN with anyone", false, false))
        assertEquals(SmsCat.Offers, classify("JD-MYNTRA", "Use code 2024 to get 20% off today", false, false))
        assertEquals(SmsCat.Offers, classify("AG-AIRTEL-P", "Rs. 1099 ka recharge karein aur sabhi handsets par 84 din tak Unlimited Data", false, false))
        assertEquals(SmsCat.Offers, classify("AD-650025-P", "Your Airtel txn code is 4821", false, false))
        assertEquals(SmsCat.Offers, classify("JD-AIRTEL", "Recharge with Rs 299 today and get 2GB/day", false, false))
        assertEquals(SmsCat.Transactions, classify("JD-HDFCBK-S", "Rs 2,450.00 debited from A/c XX4821", false, false))
        assertEquals(SmsCat.Offers, classify("JD-SWIGGY", "Flat 50% off on your next 3 orders. Use TREAT50.", false, false))
        assertEquals(SmsCat.Personal, classify("+919987021430", "Reached the office. Call me when you are free", false, false))
        assertEquals(SmsCat.Spam, classify("+917045188230", "Congratulations! You won a cash prize of Rs 25,000. Claim at bit.ly/x", false, false))
        assertEquals(SmsCat.Personal, classify("+917045188230", "I won the match! pics at bit.ly/x", false, saved = true))
        assertEquals(SmsCat.Spam, classify("+919820011223", "hi", blocked = true, saved = true))
    }
}
