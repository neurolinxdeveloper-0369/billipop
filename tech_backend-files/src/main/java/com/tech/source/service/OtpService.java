package com.tech.source.service;

import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

@Service
public class OtpService {

    @Autowired
    private JavaMailSender mailSender;

    // Stores email -> OTP
    private final Map<String, String> otpStorage = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    public void generateAndSendOtp(String email) {
        // Generate 6-digit OTP
        int otpNum = 100000 + random.nextInt(900000);
        String otp = String.valueOf(otpNum);
        
        // Store it
        otpStorage.put(email, otp);

        // Send Email
        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, "utf-8");
            
            helper.setFrom("neurolinxdeveloper@gmail.com", "BilliPoP");
            helper.setTo(email);
            helper.setSubject("BilliPoP - Your Login OTP");
            
            String htmlContent = "<div style=\"font-family: Arial, sans-serif; max-width: 480px; margin: 0 auto; padding: 24px; border: 1px solid #fed7aa; border-radius: 12px; background-color: #fff7ed;\">" +
                    "<div style=\"text-align: center; margin-bottom: 20px;\">" +
                    "<h2 style=\"color: #ea580c; margin: 0; font-size: 24px;\">BilliPoP</h2>" +
                    "<p style=\"color: #9a3412; font-size: 13px; margin: 4px 0 0 0;\">Every Bill A Little Easier</p>" +
                    "</div>" +
                    "<div style=\"background-color: #ffffff; padding: 20px; border-radius: 8px; text-align: center; border: 1px solid #fdba74;\">" +
                    "<p style=\"color: #4b5563; font-size: 14px; margin: 0 0 12px 0;\">Your verification code is:</p>" +
                    "<div style=\"font-size: 32px; font-weight: bold; letter-spacing: 6px; color: #ea580c; margin-bottom: 12px;\">" + otp + "</div>" +
                    "<p style=\"color: #9ca3af; font-size: 12px; margin: 0;\">Please do not share this code with anyone.</p>" +
                    "</div>" +
                    "</div>";
            
            helper.setText(htmlContent, true);
            mailSender.send(mimeMessage);
            System.out.println("OTP sent to " + email + ": " + otp); // For testing visibility
        } catch (Exception e) {
            System.err.println("Failed to send email. OTP for " + email + " is: " + otp);
            e.printStackTrace();
        }
    }

    public boolean verifyOtp(String email, String otp) {
        String storedOtp = otpStorage.get(email);
        if (storedOtp != null && storedOtp.equals(otp)) {
            otpStorage.remove(email); // One-time use
            return true;
        }
        return false;
    }
}
