package app.hisaab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ParserTest {

    private static Parser.Txn spend(String sms, long paise, String merchant, String category) {
        Parser.Txn t = Parser.parse(sms);
        assertNotNull("should be a spend: " + sms, t);
        assertEquals(sms, paise, t.paise);
        assertEquals(sms, merchant, t.merchant);
        assertEquals(sms, category, Categories.guess(t.merchant, t.vpa, sms));
        return t;
    }

    @Test
    public void hdfcUpi() {
        Parser.Txn t = spend("Sent Rs.250.00\nFrom HDFC Bank A/C *1234\nTo SWIGGY\nOn 29/11/26\nRef 433512345678\nNot You?\n"
                + "Call 18002586161/SMS BLOCK UPI to 7308080808", 25000, "Swiggy", "Food");
        assertEquals("433512345678", t.ref);
        assertEquals("1234", t.last4);
    }

    @Test
    public void sbiTransferToPerson() {
        spend("Dear UPI user A/C X1234 debited by 120.0 on date 29Nov26 trf to RAMESH KUMAR Refno 433598765432. "
                + "If not u? call 1800111109. -SBI", 12000, "Ramesh Kumar", "People");
    }

    @Test
    public void iciciMerchantCredited() {
        spend("ICICI Bank Acct XX123 debited for Rs 499.00 on 29-Nov-26; NETFLIX credited. UPI:433511112222. "
                + "Call 18002662 for dispute. SMS BLOCK 123 to 9215676766.", 49900, "Netflix", "Subscriptions");
    }

    @Test
    public void axisP2m() {
        Parser.Txn t = spend("INR 80.00 debited\nA/c no. XX1234\n29-11-26, 10:15:02\nUPI/P2M/433511223344/Rapido\n"
                + "Not you? SMS BLOCKUPI Cust ID to 919951860002\nAxis Bank", 8000, "Rapido", "Travel");
        assertEquals("433511223344", t.ref);
    }

    @Test
    public void phonepeNotification() {
        spend("Paid ₹150 to Zepto Marketplace Private Limited", 15000, "Zepto Marketplace Private Limited", "Groceries");
        spend("₹1,200 sent to Arjun Reddy successfully", 120000, "Arjun Reddy", "People");
    }

    @Test
    public void sliceCardAndUpi() {
        spend("₹1,250.50 spent on your slice card at AMAZON PAY INDIA. Available limit ₹10,000", 125050,
                "Amazon Pay India", "Shopping");
        Parser.Txn t = spend("Rs. 60 debited from your slice account for UPI payment to chai point. UPI Ref: 433500001111",
                6000, "Chai Point", "Food");
        assertEquals("433500001111", t.ref);
    }

    @Test
    public void balanceBeforeAmountAndVpa() {
        spend("Avl Bal Rs 5,000.00. Rs 300 debited from A/c XX9999 to VPA ravi.teja@okaxis", 30000, "Ravi Teja", "People");
    }

    @Test
    public void repayingSliceIsNotASpend() {
        spend("Rs 2000 debited from A/c XX12 towards slice bill payment", 200000, "Slice Bill Payment", Categories.TRANSFER);
    }

    @Test
    public void notSpends() {
        assertNull(Parser.parse("Received ₹500 from Rahul"));
        assertNull(Parser.parse("123456 is your OTP for txn of Rs 500 at Amazon. Do not share."));
        assertNull(Parser.parse("Rahul has requested ₹200 from you on PhonePe"));
        assertNull(Parser.parse("Your a/c XX1234 is credited with Rs 1000 on 29-11-26 by UPI ref 433500002222"));
        assertNull(Parser.parse("Payment of Rs 299 is due on 05-Dec for your Airtel bill"));
        assertNull(Parser.parse("Your payment of Rs 499 to Netflix has failed"));
        assertNull(Parser.parse("Get ₹100 cashback on your first bill payment. Pay now!"));
        assertNull(Parser.parse("Refund of Rs 250 for your Swiggy order has been processed"));
    }

    @Test
    public void merchantKeyIsStable() {
        assertEquals("swiggy", Parser.key("Swiggy", ""));
        assertEquals("ravitejaokaxis", Parser.key("", "ravi.teja@okaxis"));
    }
}
