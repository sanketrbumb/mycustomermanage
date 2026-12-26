package com.yourowncrm.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Validated DTO for creating and updating customer records.
 * Prevents mass-assignment of server-managed identity, tenant, and audit columns.
 */
public class CustomerUpdateRequest {

    @NotBlank @Size(max = 80)
    private String firstName;

    @Size(max = 80)
    private String middleName;

    @NotBlank @Size(max = 80)
    private String lastName;

    @Size(max = 80)
    private String preferredName;

    @Email @Size(max = 120)
    private String email;

    @Size(max = 20)
    private String phone;

    private LocalDate dob;

    @Size(max = 20)
    private String gender;

    @Size(max = 200)
    private String address1;

    @Size(max = 200)
    private String address2;

    @Size(max = 100)
    private String city;

    @Size(max = 2)
    private String state;

    @Size(max = 10)
    private String zip;

    @Size(max = 60)
    private String membershipType;

    @Size(max = 100)
    private String referralSource;

    @Size(max = 150)
    private String emergencyContact;

    @Size(max = 20)
    private String emergencyPhone;

    private String allergies;
    private String medicalNotes;
    private boolean consentOnFile;
    private LocalDate consentSignedDate;
    private boolean optInEmail;
    private boolean optInSms;

    @Size(max = 10)
    private String preferredLanguage = "en";

    private Boolean active;
    private LocalDate inactiveDate;

    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }
    public String getMiddleName() { return middleName; }
    public void setMiddleName(String middleName) { this.middleName = middleName; }
    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }
    public String getPreferredName() { return preferredName; }
    public void setPreferredName(String preferredName) { this.preferredName = preferredName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public LocalDate getDob() { return dob; }
    public void setDob(LocalDate dob) { this.dob = dob; }
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }
    public String getAddress1() { return address1; }
    public void setAddress1(String address1) { this.address1 = address1; }
    public String getAddress2() { return address2; }
    public void setAddress2(String address2) { this.address2 = address2; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getZip() { return zip; }
    public void setZip(String zip) { this.zip = zip; }
    public String getMembershipType() { return membershipType; }
    public void setMembershipType(String membershipType) { this.membershipType = membershipType; }
    public String getReferralSource() { return referralSource; }
    public void setReferralSource(String referralSource) { this.referralSource = referralSource; }
    public String getEmergencyContact() { return emergencyContact; }
    public void setEmergencyContact(String emergencyContact) { this.emergencyContact = emergencyContact; }
    public String getEmergencyPhone() { return emergencyPhone; }
    public void setEmergencyPhone(String emergencyPhone) { this.emergencyPhone = emergencyPhone; }
    public String getAllergies() { return allergies; }
    public void setAllergies(String allergies) { this.allergies = allergies; }
    public String getMedicalNotes() { return medicalNotes; }
    public void setMedicalNotes(String medicalNotes) { this.medicalNotes = medicalNotes; }
    public boolean isConsentOnFile() { return consentOnFile; }
    public void setConsentOnFile(boolean consentOnFile) { this.consentOnFile = consentOnFile; }
    public LocalDate getConsentSignedDate() { return consentSignedDate; }
    public void setConsentSignedDate(LocalDate consentSignedDate) { this.consentSignedDate = consentSignedDate; }
    public boolean isOptInEmail() { return optInEmail; }
    public void setOptInEmail(boolean optInEmail) { this.optInEmail = optInEmail; }
    public boolean isOptInSms() { return optInSms; }
    public void setOptInSms(boolean optInSms) { this.optInSms = optInSms; }
    public String getPreferredLanguage() { return preferredLanguage; }
    public void setPreferredLanguage(String preferredLanguage) { this.preferredLanguage = preferredLanguage; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
    public LocalDate getInactiveDate() { return inactiveDate; }
    public void setInactiveDate(LocalDate inactiveDate) { this.inactiveDate = inactiveDate; }
}
