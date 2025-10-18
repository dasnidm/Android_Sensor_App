
import pandas as pd
import matplotlib.pyplot as plt

def visualize_sensor_data(filepath):
    """
    Reads sensor data from a CSV file, processes it, and creates visualizations
    for accelerometer and gyroscope data.

    Args:
        filepath (str): The path to the CSV file.
    """
    try:
        # Read the CSV file into a pandas DataFrame
        df = pd.read_csv(filepath)

        # --- Data Integrity Check ---
        # Check for missing values
        if df.isnull().values.any():
            print("Warning: Missing values detected in the data.")
            # Optionally, handle missing values, e.g., by filling them
            # df.fillna(method='ffill', inplace=True)

        # Check for the expected columns
        expected_columns = ['timestamp_ns', 'acc_x', 'acc_y', 'acc_z', 'gyro_x', 'gyro_y', 'gyro_z']
        if not all(col in df.columns for col in expected_columns):
            print(f"Error: CSV file is missing one of the expected columns: {expected_columns}")
            return

        # --- Data Processing ---
        # Convert timestamp from nanoseconds to seconds, starting from zero
        df['time_s'] = (df['timestamp_ns'] - df['timestamp_ns'].iloc[0]) / 1e9

        # --- Calculate and Print Sampling Frequency ---
        num_samples = len(df)
        total_time_s = df['time_s'].iloc[-1]
        frequency = num_samples / total_time_s
        print(f"Total samples: {num_samples}")
        print(f"Total time: {total_time_s:.2f} seconds")
        print(f"Average sampling frequency: {frequency:.2f} Hz")
        
        # --- Visualization ---
        fig, (ax1, ax2) = plt.subplots(2, 1, figsize=(12, 10), sharex=True)

        # Plot Accelerometer Data
        ax1.plot(df['time_s'], df['acc_x'], label='Accel X', color='r')
        ax1.plot(df['time_s'], df['acc_y'], label='Accel Y', color='g')
        ax1.plot(df['time_s'], df['acc_z'], label='Accel Z', color='b')
        ax1.set_title('Accelerometer Data')
        ax1.set_ylabel('Acceleration (m/s^2)')
        ax1.legend()
        ax1.grid(True)

        # Plot Gyroscope Data
        ax2.plot(df['time_s'], df['gyro_x'], label='Gyro X', color='r')
        ax2.plot(df['time_s'], df['gyro_y'], label='Gyro Y', color='g')
        ax2.plot(df['time_s'], df['gyro_z'], label='Gyro Z', color='b')
        ax2.set_title('Gyroscope Data')
        ax2.set_xlabel('Time (s)')
        ax2.set_ylabel('Angular Velocity (rad/s)')
        ax2.legend()
        ax2.grid(True)

        plt.tight_layout()
        plt.show()

    except FileNotFoundError:
        print(f"Error: The file was not found at {filepath}")
    except Exception as e:
        print(f"An unexpected error occurred: {e}")

if __name__ == '__main__':
    # The name of the CSV file found in the directory
    csv_file = 'bt1.csv'
    visualize_sensor_data(csv_file)
