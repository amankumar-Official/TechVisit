# Customer reviews and repair photos

This update keeps the existing TechVisit booking, technician acceptance and repair workflow. Both the Spring Boot backend and the Angular frontend have changed.

## Run the update

1. Extract the project into a fresh folder. Keep your current local configuration and MySQL database. Back up the database before upgrading an existing deployment.
2. Follow [README.md](README.md) for first-time setup. With Java 21, Maven 3.9+, MySQL 8.4 and Node 24 installed, run `mvn spring-boot:run` from `backend`. The first run downloads the WebP image reader. Hibernate creates the `repair_reviews` table using the existing schema update setting.
3. In a second terminal, run `npm ci` and then `npm start` from `frontend`. Open [TechVisit](http://localhost:4200). Existing bookings without photos remain readable. You can still submit a booking without photos.

## Try the two features

### 1. Rate a completed visit

- Sign in as the customer who booked the visit. Open **My Repair Requests**, select a completed repair and choose **Rate visit**.
- Give 1–5 stars and optionally write up to 1,000 characters. Select the sharing checkbox only if you want the comment to appear on the homepage. You can use **Edit review** to change the rating, comment or sharing choice. Each booking counts once.
- The technician’s average and review count appear beside their existing details. Ratings count even if the customer leaves the comment blank or keeps it off the homepage.
- **What customers say** appears on the homepage once there is a shared, visible comment. It shows up to six recent comments with the star rating and device type. TechVisit omits customer names and booking numbers from these cards.
- Administrators can open **Dashboard → Customer reviews** to see feedback, including comments kept off the homepage. **Hide review** removes the rating from the average and the comment from the homepage. **Restore** respects the customer's sharing choice.

### 2. Add photos to a problem

- On the first booking step, add a device problem and choose **Choose photos** or **Camera**. You can also drag images into the upload area. The camera button uses the device's file picker and requests the rear camera where supported.
- Each problem accepts up to three JPEG, PNG or WebP photos of up to 5 MB each. Tap a preview to enlarge it. Replace or remove it before sending the booking.
- To check the grouping, report two problems and attach a photo only to the second. In **Workbench → Available Requests**, verify that the thumbnail appears under that problem. Open it, then accept and complete the repair as usual.
- The booking customer, admins and active technicians viewing open, unexpired requests can open photos. After acceptance, only the assigned technician retains technician access. The customer can reopen photos in **My Repair Requests**, and staff can use the job details page. Public tracking does not include photos.

## Keep photos available

The backend stores JPEG images and thumbnails in `~/.techvisit/repair-photos` by default. Set `TECHVISIT_PHOTO_DIR` to a writable, persistent directory before starting the backend to use a different location. Mount a persistent volume there on a hosted server. Copy existing images if changing directories, and back up that folder alongside MySQL.

Each problem stores its `photoIds` in the existing `job_cards.reported_issues` JSON column. The backend checks the actual image format and rejects invalid images, images over 50 megapixels or edges over 16,384 pixels. It saves a display copy up to 2,560 pixels on the longest edge and a thumbnail up to 360 pixels. It removes newly written files if booking creation fails.

If a reverse proxy limits request sizes, allow enough space for the expected number of attachments. The backend's 301 MB multipart ceiling covers the maximum of 20 problems with three 5 MB images each, plus form data.
